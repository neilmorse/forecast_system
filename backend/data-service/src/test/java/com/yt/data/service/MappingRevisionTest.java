package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import com.yt.data.service.MappingService.BatchMapping;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({MappingService.class, ImportQueryService.class})
class MappingRevisionTest extends ReviewServiceTestSupport {
    @Autowired MappingService mappings;
    @Autowired ImportQueryService queries;
    @Autowired ConfirmationService confirmations;

    @AfterEach
    void deleteTestMappingsBeforeBatches() {
        jdbc.update("DELETE FROM import_column_mapping WHERE scope_id=?", scope);
    }

    // Implements: [AC-23] [AC-27] [AC-30]
    @ParameterizedTest(name = "AC-27/30 {0} 重存或拒绝重复目标保留预览，实质修改后旧预览不能提交")
    @ValueSource(strings = {"READY", "REVIEW_REQUIRED"})
    void mappingRevisionInvalidatesOnlySupersededPreviews(String initialStatus) throws Exception {
        commit(preview(scope, fileOf(Format.CSV, "first"), Format.CSV));
        byte[] bytes = fileOf(Format.CSV, "headcountChange");
        Batch batch = previews.upload(jwt, scope, "review.csv", new ByteArrayInputStream(bytes)).batch;
        BatchMapping initial = mappings.read(jwt, scope, batch.id);
        List<ColumnSelection> choices = initial.columns.stream()
                .map(c -> new ColumnSelection(c.sourceIndex, c.targetField, null)).collect(Collectors.toList());
        BatchMapping saved = mappings.save(jwt, scope, batch.id, initial.revision, choices);
        batch = previews.preview(jwt, scope, batch.id, saved.revision, "review.csv", new ByteArrayInputStream(bytes)).batch;
        if ("READY".equals(initialStatus)) {
            batch = confirmations.replace(jwt, scope, batch.id, batch.revision,
                    Collections.singletonList(new Confirmation(2, "headcount", "已核对人数勘误")));
        }
        final long id = batch.id;
        final long revision = batch.revision;
        assertThat(batch.status).isEqualTo(initialStatus);
        BatchMapping before = mappings.read(jwt, scope, id);
        int index = choices.stream().filter(c -> "headcount".equals(c.targetField)).findFirst().get().sourceIndex;
        assertThat(before.columns.get(index - 1).sampleValues).containsExactly("5");

        assertThat(mappings.save(jwt, scope, id, revision, choices)).usingRecursiveComparison().isEqualTo(before);
        choices.set(index - 1, new ColumnSelection(index, "companyName", null));
        assertThatThrownBy(() -> mappings.save(jwt, scope, id, revision, choices))
                .isInstanceOfSatisfying(ColumnSelection.DuplicateTargetMapping.class, failure -> {
                    assertThat(failure.code).isEqualTo("DUPLICATE_TARGET_MAPPING");
                    assertThat(failure.issues).extracting(i -> i.sourceIndex).containsExactlyInAnyOrder(1, index);
                });
        assertThat(mappings.read(jwt, scope, id)).usingRecursiveComparison().isEqualTo(before);
        assertThat(queries.detail(jwt, scope, id).batch.status).isEqualTo(initialStatus);
        assertThat(queries.rows(jwt, scope, id, 1, 20).total).isOne();

        choices.set(index - 1, new ColumnSelection(index, null, null));
        BatchMapping changed = mappings.save(jwt, scope, id, revision, choices);
        assertThat(changed.revision).isEqualTo(revision + 1);
        assertThat(changed.columns.get(index - 1).sampleValues).isEmpty();
        assertThat(queries.detail(jwt, scope, id).batch.status).isEqualTo("PENDING_VALIDATION");
        assertThat(queries.rows(jwt, scope, id, 1, 20).total).isZero();
        assertThat(batches.findChanges(scope, id)).hasSize(1);
        assertSubmitConflict(id, revision, "BATCH_REVISION_CONFLICT");
        assertSubmitConflict(id, changed.revision, "PREVIEW_REQUIRED");
        assertThat(mappings.read(jwt, scope, id)).usingRecursiveComparison().isEqualTo(changed);
        assertThat(publications.findPublications(scope)).extracting(p -> p.headcount).containsExactly("3");
        assertThat(count("successful_import", scope)).isOne();
    }

    private void assertSubmitConflict(long id, long revision, String code) {
        assertThatThrownBy(() -> submissions.submit(jwt, scope, id, revision))
                .isInstanceOfSatisfying(ResponseStatusException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.getReason()).isEqualTo(code);
                });
    }
}
