package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@Import(MappingService.class)
class RebuildConfirmationTest extends ReviewServiceTestSupport {
    @Autowired MappingService mappings;
    @Autowired ConfirmationService confirmations;
    @SpyBean ImportBatchMapper writes;
    private byte[] original;
    private Batch confirmed;
    private long otherPublication;
    private List<ColumnSelection> choices;

    enum Difference {
        IDENTICAL, PUBLICATION, ROW, FIELD, PREVIOUS_VALUE, PROPOSED_VALUE,
        PREVIOUS_EVIDENCE, SOURCE, OBTAINED_AT, SOURCE_NUMBER, URL, PROVENANCE, UNVERIFIABLE_PROVENANCE
    }

    void prepare() throws Exception {
        Batch seed = commit(preview(scope, fileOf(Format.CSV, "first", "educationMissing"), Format.CSV));
        otherPublication = batches.findRows(scope, seed.id).get(1).publicationId;
        original = fileOf(Format.CSV, "headcountChange", "differentIdentifiers");
        Batch uploaded = previews.upload(jwt, scope, "review.csv", new ByteArrayInputStream(original)).batch;
        choices = mappings.read(jwt, scope, uploaded.id).columns.stream()
                .map(c -> new ColumnSelection(c.sourceIndex, c.targetField, null)).collect(Collectors.toList());
        long revision = mappings.save(jwt, scope, uploaded.id, uploaded.revision, choices).revision;
        Batch pending = rebuild(uploaded.id, revision);
        confirmed = confirmations.replace(jwt, scope, pending.id, pending.revision,
                Collections.singletonList(new Confirmation(2, "headcount", "核对人数勘误")));
        assertThat(confirmed.status).isEqualTo("READY");
    }

    private long remap() {
        choices.replaceAll(c -> "region".equals(c.targetField) ? new ColumnSelection(c.sourceIndex, null, null) : c);
        return mappings.save(jwt, scope, confirmed.id, confirmed.revision, choices).revision;
    }

    private Batch rebuild(long id, long revision) throws Exception {
        return previews.preview(jwt, scope, id, revision, "review.csv", new ByteArrayInputStream(original)).batch;
    }

    // Implements: [AC-19] [AC-21] [AC-22] [AC-30]. Vary one part of the stored comparison at a time.
    @ParameterizedTest(name = "AC-30 {0} 六项可核对且完全相同才沿用核验，否则未核验更新整批退回")
    @EnumSource(Difference.class)
    void onlyIdenticalVerifiableEvidenceKeepsConfirmation(Difference difference) throws Exception {
        prepare();
        long revision = remap();
        FieldChange prior = batches.findChanges(scope, confirmed.id).get(0);
        String row = "UPDATE import_row SET ";
        String change = "UPDATE import_field_change SET ";
        String where = " WHERE scope_id=? AND batch_id=? AND `row_number`=2";
        String update;
        switch (difference) {
            case IDENTICAL: update = null; break;
            case PUBLICATION: update = row + "publication_id=" + otherPublication; break;
            case ROW: update = change + "`row_number`=3"; break;
            case FIELD: update = change + "field_code='region'"; break;
            case PREVIOUS_VALUE: update = change + "previous_value='4'"; break;
            case PROPOSED_VALUE: update = change + "proposed_value='6'"; break;
            case PREVIOUS_EVIDENCE:
                update = change + "previous_evidence_id=" + publications.findFieldSources(scope, otherPublication).get(0).evidenceId;
                break;
            case SOURCE: update = row + "source_id=202"; break;
            case OBTAINED_AT: update = row + "obtained_at=obtained_at + INTERVAL 1 SECOND"; break;
            case SOURCE_NUMBER: update = row + "source_publication_number='另一编号'"; break;
            case URL: update = row + "original_url=NULL"; break;
            case PROVENANCE: update = row + "provenance='另一出处'"; break;
            case UNVERIFIABLE_PROVENANCE:
                jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY('sourceChannel','companyName',"
                        + "'jobTitle','obtainedAt','headcount','confirmationBasis') WHERE scope_id=? AND source_id=201", scope);
                update = null;
                break;
            default: throw new AssertionError(difference);
        }
        if (update != null) assertThat(jdbc.update(update + where, scope, confirmed.id)).isOne();

        Batch rebuilt = rebuild(confirmed.id, revision);
        assertThat(rebuilt.revision).isEqualTo(revision + 1);
        FieldChange current = batches.findChanges(scope, confirmed.id).get(0);
        if (difference == Difference.IDENTICAL) {
            assertThat(rebuilt.status).isEqualTo("READY");
            assertThat(current).usingRecursiveComparison().isEqualTo(prior);
            assertThat(commit(rebuilt).status).isEqualTo("COMMITTED");
        } else {
            assertThat(rebuilt.status).as(difference.name()).isEqualTo("REVIEW_REQUIRED");
            assertThat(current.basis).isNull();
            assertThat(current.confirmedBy).isNull();
            assertThat(current.confirmedAt).isNull();
            assertThat(commit(rebuilt).status).isEqualTo("REJECTED");
            assertThat(count("successful_import", scope)).isOne();
            assertThat(publications.findPublications(scope)).extracting(p -> p.headcount).containsExactly("3", "3");
        }
    }

    // Implements: [AC-30] [INV-07]
    @Test
    @DisplayName("AC-30 新预览写入失败，回滚行、核验依据、状态和修订号")
    void failedReplacementRollsBack() throws Exception {
        prepare();
        long revision = remap();
        Map<String, List<Map<String, Object>>> before = ImportDatabaseSnapshot.capture(jdbc, scope);
        doThrow(new DataIntegrityViolationException("合成差异写入失败")).when(writes).insertChange(any());
        assertThatThrownBy(() -> rebuild(confirmed.id, revision)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(ImportDatabaseSnapshot.capture(jdbc, scope)).usingRecursiveComparison().isEqualTo(before);
    }

    @AfterEach
    void deleteTestMappingsBeforeBatches() {
        jdbc.update("DELETE FROM import_column_mapping WHERE scope_id=?", scope);
    }
}
