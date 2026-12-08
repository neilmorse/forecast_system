package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SuccessfulImportMapper;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.yt.data.mapper.ImportLockTestSupport.await;
import static com.yt.data.mapper.ImportLockTestSupport.awaitRowLockWait;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

@EnabledIfEnvironmentVariable(named = "USER_DB_TEST_URL", matches = ".+")
class ImportTransactionRollbackTest extends ReviewServiceTestSupport {
    @Autowired DataSource database;
    @Autowired PlatformTransactionManager transactions;
    @Autowired SourcePolicyMapper scopes;
    @Autowired SourcePolicy sourcePolicy;
    @Autowired PublicationIdentityMapper identities;
    @Autowired ImportBatchVisibility visibility;
    @Autowired SuccessfulImportMapper successful;
    @Autowired ReviewPreview review;
    @Autowired ConfirmationService confirmations;
    @Autowired ObjectMapper json;

    private enum Fault {
        DUPLICATE_KEY(1062), LOCK_TIMEOUT(1205), DEADLOCK(1213);

        private final int mysqlCode;

        Fault(int mysqlCode) {
            this.mysqlCode = mysqlCode;
        }
    }

    // Verifies: [AC-19] [AC-21] [AC-23] [INV-07].
    @ParameterizedTest(name = "AC-19/21/23 数据库 {0} 使整批回滚，同批重试只生效一次")
    @EnumSource(Fault.class)
    void rollsBackTheWholeSubmissionBeforeRetryingTheSameBatch(Fault fault) throws Exception {
        JdbcTemplate users = ImportDatabaseSnapshot.userDatabase();
        String username = "t096_" + scope;
        users.update("INSERT INTO user_account (username, password_hash, status) VALUES (?, '{noop}synthetic', 'ACTIVE')", username);
        long actorId = users.queryForObject("SELECT id FROM user_account WHERE username=?", Long.class, username);
        Jwt actor = Jwt.withTokenValue("synthetic-rollback").header("alg", "RS256").subject(Long.toString(actorId)).build();
        try {
            users.update("INSERT INTO auth_scope (id, label) VALUES (?, '合成回滚范围')", scope);
            users.update("INSERT INTO user_role (user_id, role_code) VALUES (?, 'DATA_ANALYST')", actorId);
            users.update("INSERT INTO scope_grant (user_id, scope_id) VALUES (?, ?)", actorId, scope);
            List<Map<String, Object>> userBefore = authorizationSnapshot(users, actorId);
            assertThat(userBefore).hasSize(1);

            Batch seeded = submit(actor, preview(actor, "first"));
            long existing = batches.findRows(scope, seeded.id).get(0).publicationId;
            // Implements: [AC-24]. The same transaction carries approved skills and a restricted contact line.
            String contact = "privacy-contact-ac24@example.test";
            ((ObjectNode) fixture.required("rows").required("educationMissing"))
                    .put("jobDescription", "技能：合成隐私核验技能\n联系：" + contact);
            Batch pending = preview(actor, "headcountChange", "educationMissing");
            Batch ready = confirmations.replace(actor, scope, pending.id, pending.revision,
                    Collections.singletonList(new Confirmation(2, "headcount", "核对人数勘误")));
            assertThat(ready.status).isEqualTo("READY");
            Map<String, List<Map<String, Object>>> before = ImportDatabaseSnapshot.capture(jdbc, scope);

            assertThat(before.toString()).contains("合成隐私核验技能").doesNotContain(contact);
            failAfterWrites(fault, actor, ready);

            assertThat(ImportDatabaseSnapshot.capture(jdbc, scope)).usingRecursiveComparison().isEqualTo(before);
            assertThat(authorizationSnapshot(users, actorId)).isEqualTo(userBefore);
            assertThat(submit(actor, ready).status).isEqualTo("COMMITTED");
            Map<String, List<Map<String, Object>>> committed = ImportDatabaseSnapshot.capture(jdbc, scope);
            assertThat(committed.toString()).contains("合成隐私核验技能").doesNotContain(contact);
            assertThat(submit(actor, ready).id).isEqualTo(ready.id);
            assertThat(ImportDatabaseSnapshot.capture(jdbc, scope)).usingRecursiveComparison().isEqualTo(committed);
            assertThat(authorizationSnapshot(users, actorId)).isEqualTo(userBefore);
            assertThat(publications.findPublication(scope, existing)).hasValueSatisfying(publication -> {
                assertThat(publication.headcount).isEqualTo("5");
                assertThat(publication.education).isEqualTo("本科");
                assertThat(publication.recordVersion).isEqualTo(2);
            });
            assertThat(batches.findChanges(scope, ready.id)).singleElement().satisfies(change -> {
                assertThat(change.confirmedBy).isEqualTo(actorId);
                assertThat(change.basis).isEqualTo("核对人数勘误");
            });
            assertThat(count("recruitment_publication", scope)).isEqualTo(2);
            assertThat(count("publication_source", scope)).isEqualTo(3);
            assertThat(count("publication_identifier", scope)).isEqualTo(4);
            assertThat(count("successful_import", scope)).isEqualTo(2);
        } finally {
            users.update("DELETE FROM scope_grant WHERE scope_id=? AND user_id=?", scope, actorId);
            users.update("DELETE FROM user_role WHERE user_id=?", actorId);
            users.update("DELETE FROM auth_scope WHERE id=?", scope);
            users.update("DELETE FROM user_account WHERE id=?", actorId);
        }
    }

    private List<Map<String, Object>> authorizationSnapshot(JdbcTemplate users, long actorId) {
        return users.queryForList("SELECT account.status, roles.role_code, grants.scope_id, scope.label FROM user_account account "
                + "JOIN user_role roles ON roles.user_id=account.id JOIN scope_grant grants ON grants.user_id=account.id "
                + "JOIN auth_scope scope ON scope.id=grants.scope_id WHERE account.id=? AND scope.id=?", actorId, scope);
    }

    private Batch preview(Jwt actor, String... rows) throws IOException {
        return previews.preview(actor, scope, "review.csv", new ByteArrayInputStream(fileOf(Format.CSV, rows))).batch;
    }

    private Batch submit(Jwt actor, Batch ready) {
        return submissions.submit(actor, scope, ready.id, ready.revision).batch;
    }

    private void failAfterWrites(Fault fault, Jwt actor, Batch ready) throws Exception {
        CountDownLatch blockerReady = new CountDownLatch(1);
        CountDownLatch continueBlocker = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        long guard = newScope();
        try {
            Future<?> blocker = fault == Fault.DUPLICATE_KEY ? null : executor.submit(() -> {
                blockScope(fault, guard, blockerReady, continueBlocker);
                return null;
            });
            if (blocker != null) {
                await(blockerReady);
            }
            SuccessfulImportMapper faulting = mock(SuccessfulImportMapper.class, delegatesTo(successful));
            doAnswer(call -> {
                Batch batch = call.getArgument(0);
                int inserted = successful.insert(batch);
                assertThat(inserted).isEqualTo(1);
                assertThat(count("recruitment_publication", scope)).isEqualTo(2);
                assertThat(count("publication_source", scope)).isEqualTo(3);
                assertThat(count("publication_identifier", scope)).isEqualTo(4);
                assertThat(count("successful_import", scope)).isEqualTo(2);
                assertThat(jdbc.queryForObject("SELECT status FROM import_batch WHERE scope_id=? AND id=?",
                        String.class, scope, batch.id)).isEqualTo("COMMITTED");
                failInDatabase(fault, guard, continueBlocker);
                throw new AssertionError("预期 MySQL 操作失败");
            }).when(faulting).insert(any(Batch.class));
            ImportSubmitService subject = new ImportSubmitService(authorization, scopes, sourcePolicy, batches, publications,
                    identities, transactions, visibility, new SuccessfulImports(faulting, batches, visibility, sourcePolicy),
                    review, json);

            assertThatThrownBy(() -> subject.submit(actor, scope, ready.id, ready.revision))
                    .isInstanceOf(DataAccessException.class).hasRootCauseInstanceOf(SQLException.class)
                    .satisfies(failure -> assertThat(((SQLException) ((DataAccessException) failure).getMostSpecificCause()).getErrorCode())
                            .isEqualTo(fault.mysqlCode));

            continueBlocker.countDown();
            if (blocker != null) {
                blocker.get(10, TimeUnit.SECONDS);
            }
        } finally {
            continueBlocker.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void blockScope(Fault fault, long guard, CountDownLatch ready, CountDownLatch proceed) throws Exception {
        try (Connection connection = database.getConnection()) {
            connection.setAutoCommit(false);
            JdbcTemplate blocker = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            lock(blocker, guard);
            if (fault == Fault.DEADLOCK) {
                // InnoDB rolls back the smaller transaction. Make the other transaction heavier.
                for (long id = 1000; id < 1040; id++) {
                    blocker.update("INSERT INTO scope_control (scope_id) VALUES (?)", id);
                }
            }
            ready.countDown();
            await(proceed);
            if (fault == Fault.DEADLOCK) {
                lock(blocker, scope);
            }
            connection.rollback();
        }
    }

    private void failInDatabase(Fault fault, long guard, CountDownLatch proceed) throws InterruptedException {
        switch (fault) {
            case DUPLICATE_KEY:
                jdbc.update("INSERT INTO scope_control (scope_id) VALUES (?)", scope);
                break;
            case LOCK_TIMEOUT:
                assertThat(jdbc.queryForObject("SELECT @@innodb_rollback_on_timeout", Integer.class)).isZero();
                int timeout = jdbc.queryForObject("SELECT @@SESSION.innodb_lock_wait_timeout", Integer.class);
                jdbc.execute("SET SESSION innodb_lock_wait_timeout=1");
                try {
                    lock(jdbc, guard);
                } finally {
                    jdbc.execute("SET SESSION innodb_lock_wait_timeout=" + timeout);
                }
                break;
            case DEADLOCK:
                proceed.countDown();
                awaitRowLockWait(jdbc);
                lock(jdbc, guard);
                break;
            default:
                throw new AssertionError(fault);
        }
    }

    private static void lock(JdbcTemplate database, long scope) {
        assertThat(database.queryForObject("SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE",
                Long.class, scope)).isEqualTo(scope);
    }
}
