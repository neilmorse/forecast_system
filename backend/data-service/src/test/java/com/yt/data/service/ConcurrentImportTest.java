package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.SuccessfulImportMapper;
import com.yt.data.parse.ImportCaseFiles.Format;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static com.yt.data.mapper.ImportLockTestSupport.await;
import static com.yt.data.mapper.ImportLockTestSupport.awaitRowLockWait;
import static com.yt.data.security.AuthorizationClient.Action.SAVE_MAPPING;
import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ImportAutoConfiguration(TransactionAutoConfiguration.class)
@Import(MappingService.class)
class ConcurrentImportTest extends ReviewServiceTestSupport {
    @Autowired SuccessfulImportMapper successful;
    @Autowired MappingService mappings;

    private final Jwt otherSession = Jwt.withTokenValue("synthetic-retry").header("alg", "RS256").subject("10102").build();

    private enum Order {
        FIRST_PREVIEW_FIRST, SECOND_PREVIEW_FIRST, SAME_BATCH
    }

    // Verifies: [REQ-02] [AC-19] [AC-23] [INV-07].
    @ParameterizedTest(name = "AC-19/23 同一授权范围并行提交只生效一次，时序 {0}")
    @EnumSource(Order.class)
    void returnsTheBatchThatAcquiredTheScopeLockFirst(Order order) throws Exception {
        byte[] bytes = fileOf(Format.CSV, "first");
        Batch firstPreview = preview(scope, bytes, Format.CSV);
        Batch secondPreview = order == Order.SAME_BATCH ? firstPreview : preview(scope, bytes, Format.CSV);
        Batch first = order == Order.SECOND_PREVIEW_FIRST ? secondPreview : firstPreview;
        Batch second = order == Order.SECOND_PREVIEW_FIRST ? firstPreview : secondPreview;
        CountDownLatch firstAuthorized = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        AtomicLong firstConnection = new AtomicLong();
        AtomicLong secondConnection = new AtomicLong();
        doAnswer(call -> {
            firstConnection.set(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
            firstAuthorized.countDown();
            await(releaseFirst);
            return null;
        }).when(authorization).check(jwt, Long.toString(scope), SUBMIT);
        doAnswer(call -> {
            secondConnection.set(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class));
            return null;
        }).when(authorization).check(otherSession, Long.toString(scope), SUBMIT);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ImportBatchResult> firstResponse = executor.submit(() -> submit(jwt, first));
            await(firstAuthorized);
            Future<ImportBatchResult> secondResponse = executor.submit(() -> submit(otherSession, second));
            awaitRowLockWait(jdbc);
            assertThat(secondConnection.get()).as("等待范围锁时尚未通过最终授权").isZero();
            assertThat(count("successful_import", scope)).isZero();
            releaseFirst.countDown();

            assertEffectiveResult(firstResponse.get(10, TimeUnit.SECONDS), first.id);
            assertEffectiveResult(secondResponse.get(10, TimeUnit.SECONDS), first.id);
            assertThat(secondConnection.get()).isPositive().isNotEqualTo(firstConnection.get());
            verify(authorization).check(jwt, Long.toString(scope), SUBMIT);
            verify(authorization).check(otherSession, Long.toString(scope), SUBMIT);
            assertWrittenOnce(first);
            assertThat(count("import_batch", scope)).isEqualTo(order == Order.SAME_BATCH ? 1 : 2);
            if (first.id != second.id) {
                assertThat(batches.findBatch(scope, second.id)).hasValueSatisfying(batch -> assertThat(batch.status).isEqualTo("READY"));
                assertThat(publications.findEvidenceByBatch(scope, second.id)).isEmpty();
            }
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    // Verifies: [AC-19] [INV-07].
    @Test
    @DisplayName("AC-19 成功回执丢失后，同批重试和同文件重传均取得原结果")
    void replaysTheCommittedResultAfterTheCallerDiscardsTheResponse() throws Exception {
        byte[] bytes = fileOf(Format.CSV, "first");
        Batch original = preview(scope, bytes, Format.CSV);

        submit(jwt, original); // The caller discards the first response after the transaction has committed.
        assertWrittenOnce(original);

        assertEffectiveResult(submit(jwt, original), original.id);
        Batch reuploaded = preview(scope, bytes, Format.CSV);
        assertThat(reuploaded.id).isEqualTo(original.id);
        assertThat(reuploaded.status).isEqualTo("COMMITTED");
        verify(authorization, times(2)).check(jwt, Long.toString(scope), SUBMIT);
        assertThat(count("import_batch", scope)).isEqualTo(1);
        assertWrittenOnce(original);
    }

    private ImportBatchResult submit(Jwt session, Batch batch) {
        return submissions.submit(session, scope, batch.id, batch.revision);
    }

    @AfterEach
    void deleteMappingsBeforeTestScope() {
        jdbc.update("DELETE FROM import_column_mapping WHERE scope_id=?", scope);
    }

    private enum OldRequest { PREVIEW, SUBMIT }

    // Implements: [AC-23] [AC-30]. A mapping change owns the scope lock before the old request can write.
    @ParameterizedTest(name = "AC-23/30 实质改映射持锁期间旧修订 {0} 等待，随后返回修订冲突")
    @EnumSource(OldRequest.class)
    void oldRevisionCannotOverwriteChangedMapping(OldRequest request) throws Exception {
        byte[] file = fileOf(Format.CSV, "first");
        long id = previews.upload(jwt, scope, "standard.csv", new ByteArrayInputStream(file)).batch.id;
        MappingService.BatchMapping initial = mappings.read(jwt, scope, id);
        List<ColumnSelection> choices = initial.columns.stream()
                .map(c -> new ColumnSelection(c.sourceIndex, c.targetField, null)).collect(Collectors.toList());
        long saved = mappings.save(jwt, scope, id, initial.revision, choices).revision;
        long revision = previews.preview(jwt, scope, id, saved, "standard.csv", new ByteArrayInputStream(file)).batch.revision;
        int position = choices.stream().filter(c -> "headcount".equals(c.targetField)).findFirst().get().sourceIndex;
        choices.set(position - 1, new ColumnSelection(position, null, null));
        CountDownLatch writing = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(call -> {
            writing.countDown();
            await(release);
            return null;
        }).when(authorization).check(jwt, Long.toString(scope), SAVE_MAPPING);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MappingService.BatchMapping> writer = pool.submit(() -> mappings.save(jwt, scope, id, revision, choices));
            await(writing);
            Future<?> stale = pool.submit(() -> {
                assertThatThrownBy(() -> {
                    if (request == OldRequest.PREVIEW) {
                        previews.preview(jwt, scope, id, revision, "standard.csv", new ByteArrayInputStream(file));
                    } else {
                        submissions.submit(jwt, scope, id, revision);
                    }
                }).isInstanceOfSatisfying(ResponseStatusException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.getReason()).isEqualTo("BATCH_REVISION_CONFLICT");
                });
            });
            awaitRowLockWait(jdbc);
            release.countDown();
            assertThat(writer.get(10, TimeUnit.SECONDS).revision).isEqualTo(revision + 1);
            stale.get(10, TimeUnit.SECONDS);
            assertThat(batches.findBatch(scope, id)).hasValueSatisfying(batch -> {
                assertThat(batch.status).isEqualTo("PENDING_VALIDATION");
                assertThat(batch.revision).isEqualTo(revision + 1);
            });
            assertThat(count("successful_import", scope)).isZero();
            assertThat(count("recruitment_publication", scope)).isZero();
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private static void assertEffectiveResult(ImportBatchResult result, long batchId) {
        assertThat(result.batch.id).isEqualTo(batchId);
        assertThat(result.batch.status).isEqualTo("COMMITTED");
        assertThat(result.batch.completedAt).isNotNull();
        assertThat(result.insertCount).isEqualTo(1);
        assertThat(result.errorRows).isZero();
    }

    private void assertWrittenOnce(Batch batch) {
        assertThat(successful.find(scope, batch.fileDigest, batch.sheetIndex)).hasValueSatisfying(original -> {
            assertThat(original.id).isEqualTo(batch.id);
            assertThat(original.status).isEqualTo("COMMITTED");
        });
        assertThat(publications.findEvidenceByBatch(scope, batch.id)).hasSize(1);
        assertThat(count("successful_import", scope)).isEqualTo(1);
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
        assertThat(count("publication_source", scope)).isEqualTo(1);
        assertThat(count("publication_identifier", scope)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_batch WHERE scope_id=? AND status='COMMITTED'",
                Integer.class, scope)).isEqualTo(1);
    }
}
