package com.yt.data.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static com.yt.data.service.PublicationMatcher.digest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.doAnswer;

class PreviewStaleTest extends ReviewServiceTestSupport {
    @Autowired DataSource database;
    @Autowired ConfirmationService confirmations;

    private enum Change {
        VERSION("已命中的发布版本变化", "headcountChange"),
        IDENTIFIER_HIT("原未命中的可靠标识命中", "differentIdentifiers"),
        IDENTIFIER_ASSOCIATION("原已命中的可靠标识改指另一发布", "firstNewEvidence"),
        SAME_PUBLICATION_HIT("原未命中的可靠标识命中同一发布", "anotherNumber"),
        CANDIDATES("同名候选集合变化", "firstNewEvidence");

        final String label;
        final String row;

        Change(String label, String row) {
            this.label = label;
            this.row = row;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    @Test
    @DisplayName("AC-23 待核验预览中的已有发布变化时整批退回并提示重新预览")
    void rejectsAStalePreviewEvenWhenAConfirmationIsMissing() throws Exception {
        long first = seedPublications().get(0).publicationId;
        Batch pending = preview(scope, fileOf(Format.CSV, "headcountChange", "missingIdentifiers"), Format.CSV);
        assertThat(pending.status).isEqualTo("REVIEW_REQUIRED");
        assertConflict(submitWhileAnotherConnectionChanges(pending, writer -> updateHeadcount(writer, first)),
                "PREVIEW_STALE");
        assertThat(batches.findBatch(scope, pending.id)).get().extracting(batch -> batch.status).isEqualTo("REJECTED");
        assertThat(publications.findEvidenceByBatch(scope, pending.id)).isEmpty();
        assertThat(publications.findPublication(scope, first)).get().extracting(p -> p.headcount).isEqualTo("9");
    }

    // Verifies: [REQ-02] [AC-23] [INV-07].
    @ParameterizedTest(name = "AC-23 {0}，整批退回并保留已生效的数据")
    @EnumSource(Change.class)
    void rejectsTheEntireBatchAfterARelevantChange(Change change) throws Exception {
        List<Row> original = seedPublications();
        ObjectNode rows = (ObjectNode) fixture.required("rows");
        rows.set("anotherNumber", ((ObjectNode) rows.required("firstNewEvidence")).deepCopy()
                .put("sourcePublicationNumber", "000-REVIEW-B"));
        Batch preview = preview(scope, fileOf(Format.CSV, change.row, "missingIdentifiers"), Format.CSV);
        Batch ready = change == Change.VERSION ? confirmations.replace(jwt, scope, preview.id, preview.revision,
                Collections.singletonList(new Confirmation(2, "headcount", "核对人数勘误"))) : preview;
        assertThat(ready.status).isEqualTo("READY");
        long first = original.get(0).publicationId;
        long other = original.get(1).publicationId;

        Throwable failure = submitWhileAnotherConnectionChanges(ready, writer -> applyChange(writer, change, first, other));

        assertConflict(failure, "PREVIEW_STALE");
        assertThat(batches.findBatch(scope, ready.id)).hasValueSatisfying(rejected -> {
            assertThat(rejected.status).isEqualTo("REJECTED");
            assertThat(rejected.completedAt).isNotNull();
        });
        assertThat(publications.findEvidenceByBatch(scope, ready.id)).isEmpty();
        assertThat(count("recruitment_publication", scope)).isEqualTo(2);
        assertThat(count("successful_import", scope)).isEqualTo(1);
        assertThat(count("publication_source", scope)).isEqualTo(2);
        assertThat(count("publication_identifier", scope)).isEqualTo(change == Change.IDENTIFIER_ASSOCIATION ? 3 : 4);
        assertThat(publications.findPublication(scope, first)).hasValueSatisfying(publication -> {
            assertThat(publication.headcount).isEqualTo(change == Change.VERSION ? "9" : "3");
            assertThat(publication.recordVersion).isEqualTo(change == Change.VERSION ? 2L : 1L);
        });
        switch (change) {
            case IDENTIFIER_HIT:
                assertNumberOwner("000-REVIEW-B", other);
                break;
            case IDENTIFIER_ASSOCIATION:
                assertThat(jdbc.queryForObject("SELECT publication_id FROM publication_identifier "
                        + "WHERE scope_id=? AND kind='ORIGINAL_URL' AND identifier_digest=?", Long.class, scope,
                        digest("https://recruitment.example.test/Review/A?notice=1"))).isEqualTo(other);
                break;
            case SAME_PUBLICATION_HIT:
                assertNumberOwner("000-REVIEW-B", first);
                break;
            case CANDIDATES:
                assertThat(publications.findPublication(scope, other)).hasValueSatisfying(publication ->
                        assertThat(publication.companyName).isEqualTo("合成企业甲"));
                break;
            default:
                break;
        }
    }

    // Verifies: [AC-23] [INV-07].
    @Test
    @DisplayName("AC-23 旧版空快照无法复查时整批退回，重新预览可提交")
    void requestsANewPreviewIfTheLegacySnapshotCannotBeChecked() throws Exception {
        byte[] file = fileOf(Format.CSV, "first");
        Batch ready = preview(scope, file, Format.CSV);
        assertThat(jdbc.update("UPDATE import_row SET match_snapshot='{}' WHERE scope_id=? AND batch_id=?",
                scope, ready.id)).isEqualTo(1);

        assertConflict(catchThrowable(() -> commit(ready)), "PREVIEW_STALE");

        assertThat(batches.findBatch(scope, ready.id)).hasValueSatisfying(batch -> assertThat(batch.status).isEqualTo("REJECTED"));
        assertThat(count("recruitment_publication", scope)).isZero();
        assertThat(count("successful_import", scope)).isZero();
        assertThat(commit(preview(scope, file, Format.CSV)).status).isEqualTo("COMMITTED");
    }

    // Verifies: [AC-23] [INV-07].
    @Test
    @DisplayName("AC-23 无关招聘发布变化后仍可按预览整批生效")
    void commitsAfterAnUnrelatedChange() throws Exception {
        List<Row> original = seedPublications();
        Batch ready = preview(scope, fileOf(Format.CSV, "firstNewEvidence", "missingIdentifiers"), Format.CSV);
        long other = original.get(1).publicationId;

        assertThat(submitWhileAnotherConnectionChanges(ready, writer -> updateHeadcount(writer, other))).isNull();

        assertThat(batches.findBatch(scope, ready.id)).hasValueSatisfying(batch -> assertThat(batch.status).isEqualTo("COMMITTED"));
        assertThat(publications.findPublication(scope, other)).hasValueSatisfying(publication ->
                assertThat(publication.headcount).isEqualTo("9"));
        assertThat(count("successful_import", scope)).isEqualTo(2);
        assertThat(publications.findEvidenceByBatch(scope, ready.id)).hasSize(2);
    }

    // Verifies: [AC-21] [AC-23] [INV-07].
    @Test
    @DisplayName("AC-23 仅页面修订号落后时可刷新继续核对")
    void leavesTheBatchAvailableWhenOnlyTheRevisionIsOld() throws Exception {
        seedPublications();
        Batch preview = preview(scope, fileOf(Format.CSV, "headcountChange"), Format.CSV);
        Batch ready = confirmations.replace(jwt, scope, preview.id, preview.revision,
                Collections.singletonList(new Confirmation(2, "headcount", "核对人数勘误")));

        assertConflict(catchThrowable(() -> commit(preview)), "BATCH_REVISION_CONFLICT");
        assertThat(batches.findBatch(scope, ready.id)).hasValueSatisfying(current -> {
            assertThat(current.status).isEqualTo("READY");
            assertThat(current.revision).isEqualTo(ready.revision);
            assertThat(current.completedAt).isNull();
        });
        assertThat(publications.findEvidenceByBatch(scope, ready.id)).isEmpty();

        assertThat(commit(ready).status).isEqualTo("COMMITTED");
    }

    private static void assertConflict(Throwable failure, String code) {
        assertThat(failure).isInstanceOfSatisfying(ResponseStatusException.class, conflict -> {
            assertThat(conflict.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(conflict.getReason()).isEqualTo(code);
        });
    }

    private List<Row> seedPublications() throws Exception {
        Batch seeded = commit(preview(scope, fileOf(Format.CSV, "first", "educationMissing"), Format.CSV));
        List<Row> rows = batches.findRows(scope, seeded.id);
        assertThat(rows).extracting(row -> row.action, row -> row.sourcePublicationNumber)
                .containsExactly(tuple("INSERT", "000-REVIEW-A"), tuple("INSERT", "000-REVIEW-C"));
        return rows;
    }

    private Throwable submitWhileAnotherConnectionChanges(Batch ready, Consumer<JdbcTemplate> write) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch submitting = new CountDownLatch(1);
        try (Connection connection = database.getConnection()) {
            connection.setAutoCommit(false);
            JdbcTemplate writer = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            writer.queryForObject("SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE", Long.class, scope);
            Long writerConnection = writer.queryForObject("SELECT CONNECTION_ID()", Long.class);
            doAnswer(call -> {
                assertThat(jdbc.queryForObject("SELECT CONNECTION_ID()", Long.class)).isNotEqualTo(writerConnection);
                return null;
            }).when(authorization).check(jwt, Long.toString(scope), SUBMIT);
            Future<Throwable> submitted = executor.submit(() -> {
                submitting.countDown();
                return catchThrowable(() -> commit(ready));
            });
            assertThat(submitting.await(10, TimeUnit.SECONDS)).isTrue();
            write.accept(writer);
            connection.commit();
            return submitted.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    private void applyChange(JdbcTemplate writer, Change change, long first, long other) {
        switch (change) {
            case VERSION:
                updateHeadcount(writer, first);
                break;
            case IDENTIFIER_HIT:
                replaceNumber(writer, other, "000-REVIEW-C");
                break;
            case IDENTIFIER_ASSOCIATION:
                String url = "https://recruitment.example.test/Review/A?notice=1";
                long evidence = writer.queryForObject("SELECT id FROM publication_source WHERE scope_id=? AND publication_id=?",
                        Long.class, scope, other);
                assertThat(writer.update("DELETE FROM publication_identifier WHERE scope_id=? AND kind='ORIGINAL_URL' "
                        + "AND publication_id=?", scope, other)).isEqualTo(1);
                assertThat(writer.update("UPDATE publication_source SET original_url=NULL WHERE scope_id=? AND publication_id=?",
                        scope, first)).isEqualTo(1);
                assertThat(writer.update("UPDATE publication_source SET original_url=? WHERE scope_id=? AND id=?",
                        url, scope, evidence)).isEqualTo(1);
                assertThat(writer.update("UPDATE publication_identifier SET publication_id=?, evidence_id=? "
                        + "WHERE scope_id=? AND kind='ORIGINAL_URL' AND identifier_digest=?", other, evidence, scope,
                        digest(url))).isEqualTo(1);
                break;
            case SAME_PUBLICATION_HIT:
                replaceNumber(writer, first, "000-REVIEW-A");
                break;
            case CANDIDATES:
                assertThat(writer.update("UPDATE recruitment_publication SET company_name=?, job_title=?, name_digest=?, "
                        + "record_version=record_version+1 WHERE scope_id=? AND id=?", "合成企业甲", "数据分析助理",
                        digest("合成企业甲", "数据分析助理"), scope, other)).isEqualTo(1);
                break;
            default:
                throw new AssertionError(change);
        }
    }

    private void updateHeadcount(JdbcTemplate writer, long publicationId) {
        assertThat(writer.update("UPDATE recruitment_publication SET headcount='9', record_version=record_version+1 "
                + "WHERE scope_id=? AND id=?", scope, publicationId)).isEqualTo(1);
    }

    private void replaceNumber(JdbcTemplate writer, long publicationId, String previous) {
        assertThat(writer.update("UPDATE publication_source SET source_publication_number='000-REVIEW-B' "
                + "WHERE scope_id=? AND publication_id=?", scope, publicationId)).isEqualTo(1);
        assertThat(writer.update("UPDATE publication_identifier SET identifier_digest=? WHERE scope_id=? AND kind='SOURCE_NUMBER' "
                + "AND identifier_digest=?", digest("201", "000-REVIEW-B"), scope, digest("201", previous))).isEqualTo(1);
    }

    private void assertNumberOwner(String number, long publicationId) {
        assertThat(jdbc.queryForObject("SELECT publication_id FROM publication_identifier "
                + "WHERE scope_id=? AND kind='SOURCE_NUMBER' AND identifier_digest=?", Long.class, scope,
                digest("201", number))).isEqualTo(publicationId);
    }
}
