package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ColumnMappingMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportDatabaseTestConfiguration;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.SuccessfulImportMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.UploadLimits;
import com.yt.data.security.AuthorizationClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

@SpringBootTest(classes = ImportDatabaseTestConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
class ImportSubmitServiceTest {
    @Autowired private DataSource database;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ColumnMappingMapper mappings;
    @Autowired private ImportBatchMapper batches;
    @Autowired private PublicationMapper publications;
    @Autowired private PublicationIdentityMapper identities;
    @Autowired private SuccessfulImportMapper successfulFiles;
    @Autowired private SourcePolicyMapper scopes;
    @Autowired private PlatformTransactionManager transactions;

    private final Jwt jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("10101").build();
    private long scopeId;
    private AuthorizationClient authorization;
    private ImportPreviewService previews;
    private ImportSubmitService submissions;

    @BeforeEach
    void createsAnIndependentScopeInMysql() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        scopeId = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);
        jdbc.update("INSERT INTO scope_control (scope_id) VALUES (?)", scopeId);
        assertThat(jdbc.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, retain_fields, display_fields FROM scope_source_policy "
                + "WHERE scope_id=101 AND source_id=201", scopeId)).isEqualTo(1);
        authorization = mock(AuthorizationClient.class);
        ObjectMapper json = new ObjectMapper();
        SourcePolicy sourcePolicy = new SourcePolicy(scopes, json);
        PublicationQueryService publicationQueries = new PublicationQueryService(authorization, publications, scopes, sourcePolicy);
        ImportBatchVisibility visibility = new ImportBatchVisibility(batches, scopes, sourcePolicy, json, publicationQueries);
        SuccessfulImports successful = new SuccessfulImports(successfulFiles, batches, visibility, sourcePolicy);
        ReviewPreview review = new ReviewPreview(identities, publications, publicationQueries, sourcePolicy);
        previews = new ImportPreviewService(authorization, scopes, sourcePolicy, batches,
                review, successful, transactions, json,
                new CsvImportParser(), new ExcelImportParser(), new ImportRowValidator(), new UploadLimits("1MB", "16MB", 10000, 4),
                mappings, visibility);
        submissions = new ImportSubmitService(authorization, scopes, sourcePolicy, batches, publications,
                identities, transactions, visibility, successful, review, json);
    }

    @AfterEach
    void removesOnlyThisTestsScope() {
        if (scopeId != 0) {
            jdbc.update("DELETE FROM successful_import WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM import_field_change WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM publication_field_source WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM publication_identifier WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM publication_source WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM import_row WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM import_batch WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM recruitment_publication WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM scope_source_policy WHERE scope_id=?", scopeId);
            jdbc.update("DELETE FROM scope_control WHERE scope_id=?", scopeId);
        }
    }

    // Implements: [REQ-02] [INV-07] [AC-02]
    @ParameterizedTest(name = "AC-02 {0} 的合格批次一次写入全部招聘发布、来源和 COMMITTED 结果")
    @ValueSource(strings = {"valid.csv", "valid.xlsx"})
    void commitsEveryReadyRowAndItsEvidenceTogether(String filename) throws IOException {
        Batch batch = preview(filename);
        Batch anotherPreview = preview(filename);
        assertThat(batch.status).isEqualTo("READY");
        assertThat(anotherPreview.id).isNotEqualTo(batch.id);
        assertNoFormalData(batch.id);

        ImportBatchResult result = assertDoesNotThrow(() -> submissions.submit(jwt, scopeId, batch.id, batch.revision));

        assertThat(result.batch.status).isEqualTo("COMMITTED");
        assertThat(result.insertCount).isEqualTo(2);
        assertThat(result.errorRows).isZero();
        assertThat(publicationCount()).isEqualTo(2);
        List<Evidence> evidence = publications.findEvidenceByBatch(scopeId, batch.id);
        assertThat(evidence).extracting(value -> value.rowNumber).containsExactly(2, 3);
        assertThat(evidence.get(0).sourceId).isEqualTo(201);
        assertThat(evidence.get(0).obtainedAt).isEqualTo(LocalDateTime.of(2026, 11, 26, 1, 30));
        assertThat(evidence.get(0).provenance).isEqualTo("合成招聘公告甲第 1 条");
        assertThat(publications.findPublication(scopeId, evidence.get(1).publicationId)).hasValueSatisfying(publication -> {
            assertThat(publication.headcount).isNull();
            assertThat(publication.publishedOn).isNull();
        });
        assertThat(batches.findBatch(scopeId, batch.id)).hasValueSatisfying(saved -> {
            assertThat(saved.status).isEqualTo("COMMITTED");
            assertThat(saved.completedAt).isNotNull();
        });
        assertThat(submissions.submit(jwt, scopeId, batch.id, batch.revision).batch.id).isEqualTo(batch.id);
        assertThat(submissions.submit(jwt, scopeId, anotherPreview.id, anotherPreview.revision).batch.id).isEqualTo(batch.id);
        assertThat(publicationCount()).isEqualTo(2);
    }

    // Implements: [REQ-02] [INV-07] [AC-18]
    @Test
    @DisplayName("AC-18 百行三错的退回批次和旧修订号提交均不改变正式库")
    void rejectsAnInvalidBatchAndAnOldRevisionWithoutWriting() throws IOException {
        Batch rejected = preview("invalid-100.csv");
        assertThat(batches.findRows(scopeId, rejected.id).stream().filter(row -> !"[]".equals(row.issues)).count())
                .isEqualTo(3);
        assertStatus(rejected, rejected.revision, HttpStatus.UNPROCESSABLE_ENTITY);
        assertNoFormalData(rejected.id);
        assertThat(batches.findBatch(scopeId, rejected.id).get().status).isEqualTo("REJECTED");

        Batch ready = preview("valid.csv");
        jdbc.update("UPDATE import_batch SET revision=2 WHERE scope_id=? AND id=?", scopeId, ready.id);
        assertStatus(ready, ready.revision, HttpStatus.CONFLICT);
        assertNoFormalData(ready.id);
        assertThat(batches.findBatch(scopeId, ready.id).get().status).isEqualTo("READY");
    }

    // Implements: [REQ-01] [REQ-02] [AC-25]
    @Test
    @DisplayName("AC-25 提交授权在范围锁和批次锁内实时复核，被拒绝时正式库维持原样")
    void checksCurrentAuthorizationWhileBothRowsAreLocked() throws IOException {
        Batch batch = preview("valid.csv");
        doAnswer(interaction -> {
            try (Connection other = database.getConnection()) {
                other.setAutoCommit(false);
                assertLocked(other, "SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE NOWAIT", scopeId);
                assertLocked(other, "SELECT id FROM import_batch WHERE id=? FOR UPDATE NOWAIT", batch.id);
            }
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }).when(authorization).check(jwt, Long.toString(scopeId), SUBMIT);

        assertStatus(batch, batch.revision, HttpStatus.FORBIDDEN);
        assertNoFormalData(batch.id);
        assertThat(batches.findBatch(scopeId, batch.id).get().status).isEqualTo("READY");
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-25]
    @Test
    @DisplayName("AC-25 来源取得许可在预览后撤销时禁止提交")
    void rejectsASourceWhoseUseWasRevokedAfterPreview() throws IOException {
        Batch batch = preview("valid.csv");
        jdbc.update("UPDATE scope_source_policy SET can_acquire=0 WHERE scope_id=? AND source_id=201", scopeId);

        assertStatus(batch, batch.revision, HttpStatus.FORBIDDEN);
        assertNoFormalData(batch.id);
        assertThat(batches.findBatch(scopeId, batch.id).get().status).isEqualTo("READY");
    }

    // Implements: [REQ-02] [INV-07] [AC-18]
    @Test
    @DisplayName("AC-18 第二行正式来源写入失败时整笔事务回滚，已有正式数据与 READY 预览维持原样")
    void rollsBackEveryWriteWhenASecondEvidenceViolatesTheDatabaseConstraint() throws IOException {
        Batch batch = preview("valid.csv");
        Publication existing = new Publication();
        existing.scopeId = scopeId;
        existing.companyName = "既有合成企业";
        existing.jobTitle = "既有岗位";
        existing.effectiveAt = batch.createdAt;
        existing.nameDigest = new byte[32];
        assertThat(publications.insertPublication(existing)).isEqualTo(1);
        assertThat(publications.insertEvidence(scopeId, existing.id, batch.id, 3)).isEqualTo(1);

        assertThatThrownBy(() -> submissions.submit(jwt, scopeId, batch.id, batch.revision))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(publicationCount()).isEqualTo(1);
        assertThat(publications.findEvidenceByBatch(scopeId, batch.id)).singleElement()
                .satisfies(value -> assertThat(value.publicationId).isEqualTo(existing.id));
        assertThat(batches.findBatch(scopeId, batch.id).get().status).isEqualTo("READY");
        assertThat(batches.findRows(scopeId, batch.id)).allSatisfy(row -> assertThat(row.publicationId).isNull());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM successful_import WHERE scope_id=?", Integer.class, scopeId))
                .isZero();
    }

    private Batch preview(String filename) throws IOException {
        try (InputStream input = Files.newInputStream(Paths.get("..", "..", "tests", "fixtures", "imports", filename))) {
            return previews.preview(jwt, scopeId, filename, input).batch;
        }
    }

    private void assertStatus(Batch batch, long revision, HttpStatus expected) {
        assertThatThrownBy(() -> submissions.submit(jwt, scopeId, batch.id, revision))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatus()).isEqualTo(expected));
    }

    private void assertNoFormalData(long batchId) {
        assertThat(publicationCount()).isZero();
        assertThat(publications.findEvidenceByBatch(scopeId, batchId)).isEmpty();
    }

    private long publicationCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM recruitment_publication WHERE scope_id=?", Long.class, scopeId);
    }

    private static void assertLocked(Connection connection, String sql, long id) throws SQLException {
        try (PreparedStatement lock = connection.prepareStatement(sql)) {
            lock.setLong(1, id);
            assertThatThrownBy(lock::executeQuery).isInstanceOfSatisfying(SQLException.class,
                    failure -> assertThat(failure.getErrorCode()).isEqualTo(3572));
        }
    }
}
