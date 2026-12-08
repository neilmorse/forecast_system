package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class ReviewedSubmitTest extends ReviewServiceTestSupport {
    @Autowired ConfirmationService confirmations;
    @Autowired PublicationQueryService publicationQueries;

    // Implements: [REQ-02] [AC-02] [AC-29]
    @ParameterizedTest(name = "AC-29 {0} 新记录缺少全部四个分析字段，整批仍可提交")
    @EnumSource(Format.class)
    void commitsNewPublicationWithoutAnalysisFields(Format format) throws Exception {
        Batch ready = preview(scope, fileOf(format, "first"), format);
        assertThat(ready.status).isEqualTo("READY");
        assertThat(commit(ready).status).isEqualTo("COMMITTED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recruitment_publication WHERE scope_id=? "
                + "AND work_city IS NULL AND industry_category IS NULL AND skill_requirements IS NULL "
                + "AND published_on IS NULL", Integer.class, scope)).isOne();
    }

    // Verifies: [AC-19] [AC-20] [AC-21] [INV-07].
    @ParameterizedTest(name = "AC-19/20/21 {0} 混合提交新增、跳过、核验更新，空白学历保留旧值")
    @EnumSource(Format.class)
    void commitsAllThreeDecisionsTogetherAndKeepsBlankEducation(Format format) throws Exception {
        Batch original = commit(preview(scope, fileOf(format, "first", "educationMissing"), format));
        List<Row> originals = batches.findRows(scope, original.id);
        long existingId = originals.get(0).publicationId;
        long skippedId = originals.get(1).publicationId;
        Batch mixed = preview(scope, fileOf(format, "headcountChange", "educationMissing", "differentIdentifiers"), format);
        assertThat(mixed.status).isEqualTo("REVIEW_REQUIRED");

        Batch ready = confirmations.replace(jwt, scope, mixed.id, mixed.revision,
                Collections.singletonList(new Confirmation(2, "headcount", "核对人数勘误")));
        Batch completed = assertDoesNotThrow(() -> commit(ready));

        assertThat(completed.status).isEqualTo("COMMITTED");
        assertThat(batches.findRows(scope, mixed.id)).extracting(row -> row.action).containsExactly("UPDATE", "SKIP", "INSERT");
        assertThat(publications.findPublication(scope, existingId)).get()
                .extracting(p -> p.headcount, p -> p.education, p -> p.recordVersion).containsExactly("5", "本科", 2L);
        assertThat(publications.findPublication(scope, skippedId)).get().extracting(p -> p.recordVersion).isEqualTo(1L);
        assertThat(publications.findEvidenceByBatch(scope, mixed.id)).hasSize(3);
        assertThat(batches.findChanges(scope, mixed.id)).extracting(change -> change.field, change -> change.basis, change -> change.confirmedBy)
                .containsExactly(tuple("headcount", "核对人数勘误", 10101L));
        assertThat(count("recruitment_publication", scope)).isEqualTo(3);
        assertThat(count("successful_import", scope)).isEqualTo(2);
    }

    // Verifies: [AC-22] [INV-07].
    @Test
    @DisplayName("AC-22 新增与未核验更新同批退回，定位行号和字段且零生效")
    void persistsRejectionWithoutPublishingEitherRow() throws Exception {
        commit(preview(scope, fileOf(Format.CSV, "first"), Format.CSV));
        Batch mixed = preview(scope, file("unconfirmed-update", "unconfirmed", Format.CSV), Format.CSV);

        Batch rejected = assertDoesNotThrow(() -> commit(mixed));

        assertThat(rejected.status).isEqualTo("REJECTED");
        assertThat(rejected.completedAt).isNotNull();
        assertThat(batches.findBatch(scope, mixed.id)).get().extracting(batch -> batch.status).isEqualTo("REJECTED");
        Row pending = batches.findRows(scope, mixed.id).get(1);
        assertThat(new ObjectMapper().readTree(pending.issues).get(0).required("code").textValue()).isEqualTo("UNCONFIRMED_UPDATE");
        assertThat(new ObjectMapper().readTree(pending.issues).get(0).required("field").textValue()).isEqualTo("headcount");
        assertThat(pending.rowNumber).isEqualTo(3);
        assertThat(publications.findPublications(scope)).extracting(p -> p.headcount).containsExactly("3");
        assertThat(count("publication_source", scope)).isEqualTo(1);
        assertThat(count("successful_import", scope)).isEqualTo(1);
    }

    // Verifies: [AC-19] [AC-21] [AC-25].
    @Test
    @DisplayName("AC-19/21/25 同链接跨来源仍为同次发布，旧空新有记录新出处并按新来源展示")
    void supplementsAnUnknownFieldWithEvidenceFromAnotherSource() throws Exception {
        Batch original = commit(preview(scope, fileOf(Format.CSV, "educationMissing"), Format.CSV));
        long publicationId = batches.findRows(scope, original.id).get(0).publicationId;
        ((ObjectNode) fixture.required("rows").required("educationSupplemented")).put("sourceChannel", "合成招聘公告乙");
        Batch preview = preview(scope, fileOf(Format.CSV, "educationSupplemented"), Format.CSV);
        assertThat(batches.findChanges(scope, preview.id)).extracting(change -> change.previousValue).containsExactly((String) null);

        Batch ready = confirmations.replace(jwt, scope, preview.id, preview.revision,
                Collections.singletonList(new Confirmation(2, "education", "核对学历补录")));
        assertThat(assertDoesNotThrow(() -> commit(ready)).status).isEqualTo("COMMITTED");

        Evidence evidence = publications.findEvidenceByBatch(scope, preview.id).get(0);
        assertThat(evidence.publicationId).isEqualTo(publicationId);
        assertThat(evidence.sourceId).isEqualTo(202L);
        assertThat(publications.findFieldSources(scope, publicationId)).extracting(value -> value.field, value -> value.evidenceId)
                .contains(tuple("education", evidence.id));
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
        assertThat(count("publication_identifier", scope)).isEqualTo(3);
        assertThat(publicationQueries.detail(jwt, scope, publicationId).fields).containsEntry("education", "本科");
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_REMOVE(display_fields, "
                + "JSON_UNQUOTE(JSON_SEARCH(display_fields,'one','education'))) WHERE scope_id=? AND source_id=202", scope);
        assertThat(publicationQueries.detail(jwt, scope, publicationId).fields).doesNotContainKey("education");
    }

    // Verifies: [AC-19] [INV-03] [INV-07].
    @Test
    @DisplayName("AC-19 同批重复只新增一次，跳过行的获准来源仍可追溯")
    void attachesSameBatchSkippedEvidenceToTheRepresentativePublication() throws Exception {
        Batch preview = preview(scope, fileOf(Format.CSV, "first", "firstNewEvidence"), Format.CSV);
        assertThat(batches.findRows(scope, preview.id)).extracting(row -> row.action).containsExactly("INSERT", "SKIP");

        assertThat(assertDoesNotThrow(() -> commit(preview)).status).isEqualTo("COMMITTED");

        List<Row> rows = batches.findRows(scope, preview.id);
        assertThat(rows.get(0).publicationId).isNotNull().isEqualTo(rows.get(1).publicationId);
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
        assertThat(count("publication_source", scope)).isEqualTo(2);
        assertThat(count("publication_identifier", scope)).isEqualTo(2);
    }

    // Verifies: [AC-26] [INV-07], plan B3.
    @Test
    @DisplayName("AC-26 双标识冲突拒绝提交，两个发布和键保持原样")
    void aRejectedIdentifierConflictCannotBeCommitted() throws Exception {
        commit(preview(scope, fileOf(Format.CSV, "first", "differentIdentifiers"), Format.CSV));
        Batch rejected = preview(scope, fileOf(Format.CSV, "conflictingIdentifiers"), Format.CSV);
        assertThat(rejected.status).isEqualTo("REJECTED");
        assertThatThrownBy(() -> commit(rejected)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThat(count("recruitment_publication", scope)).isEqualTo(2);
        assertThat(count("publication_source", scope)).isEqualTo(2);
        assertThat(count("successful_import", scope)).isEqualTo(1);
    }

    // Verifies: [AC-21] [INV-07]. A confirmation cannot overwrite a changed official version.
    @Test
    @DisplayName("AC-21 已核验字段不得覆盖预览后变化的正式版本")
    void refusesToOverwriteAnOfficialChangeMadeAfterConfirmation() throws Exception {
        Batch original = commit(preview(scope, fileOf(Format.CSV, "first"), Format.CSV));
        long publicationId = batches.findRows(scope, original.id).get(0).publicationId;
        Batch preview = preview(scope, fileOf(Format.CSV, "headcountChange"), Format.CSV);
        Batch ready = confirmations.replace(jwt, scope, preview.id, preview.revision,
                Collections.singletonList(new Confirmation(2, "headcount", "核验人数")));
        jdbc.update("UPDATE recruitment_publication SET headcount='9', record_version=record_version+1 WHERE scope_id=? AND id=?",
                scope, publicationId);

        assertThatThrownBy(() -> commit(ready)).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(publications.findPublication(scope, publicationId)).get().extracting(p -> p.headcount).isEqualTo("9");
        assertThat(count("successful_import", scope)).isEqualTo(1);
    }
}
