package com.yt.data.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ConfirmationService.Confirmation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.yt.data.security.AuthorizationClient.Action.CONFIRM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;

class ConfirmationServiceTest extends ReviewServiceTestSupport {
    @Autowired ConfirmationService confirmations;

    private Batch preview;

    @BeforeEach
    void preparesTwoPendingChanges() throws Exception {
        commit(preview(scope, fileOf(Format.CSV, "first"), Format.CSV));
        ((ObjectNode) fixture.required("rows").required("headcountChange")).put("education", "研究生");
        preview = preview(scope, fileOf(Format.CSV, "headcountChange"), Format.CSV);
        assertThat(preview.status).isEqualTo("REVIEW_REQUIRED");
        assertThat(batches.findChanges(scope, preview.id)).hasSize(2);
    }

    // Verifies: [AC-21] [AC-22] [INV-07].
    @Test
    @DisplayName("AC-21/22 核验可部分保存、补齐及撤回，核验人和 UTC 时间由服务端记录")
    void replacesTheEntireSetAndRecordsTheCurrentActorAndClock() {
        Confirmation headcount = new Confirmation(2, "headcount", " 核对招聘人数 ");
        Confirmation education = new Confirmation(2, "education", "核对学历");
        Batch partial = confirmations.replace(jwt, scope, preview.id, 1, Collections.singletonList(headcount));
        assertThat(partial.revision).isEqualTo(2);
        assertThat(partial.status).isEqualTo("REVIEW_REQUIRED");
        assertThat(jdbc.queryForMap("SELECT basis, confirmed_by FROM import_field_change WHERE scope_id=? AND batch_id=? "
                + "AND field_code='headcount'", scope, preview.id)).containsEntry("basis", "核对招聘人数").containsEntry("confirmed_by", 10101L);
        assertThat(jdbc.queryForObject("SELECT confirmed_at FROM import_field_change WHERE scope_id=? AND batch_id=? "
                + "AND field_code='headcount'", LocalDateTime.class, scope, preview.id))
                .isEqualTo(LocalDateTime.ofInstant(CONFIRMED_AT, ZoneOffset.UTC));

        Batch full = confirmations.replace(jwt, scope, preview.id, 2, Arrays.asList(headcount, education));
        assertThat(full.status).isEqualTo("READY");
        assertThat(full.revision).isEqualTo(3);
        Batch undone = confirmations.replace(jwt, scope, preview.id, 3, Collections.emptyList());
        assertThat(undone.status).isEqualTo("REVIEW_REQUIRED");
        assertThat(undone.revision).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_field_change WHERE scope_id=? AND batch_id=? "
                + "AND (basis IS NOT NULL OR confirmed_by IS NOT NULL OR confirmed_at IS NOT NULL)", Integer.class, scope, preview.id)).isZero();
        assertThat(count("recruitment_publication", scope)).isEqualTo(1);
    }

    // Verifies: [AC-21] [AC-22].
    @ParameterizedTest(name = "AC-21/22 无效核验不改变修订号 [{0}, {1}, {2}]")
    @CsvSource({"2,headcount,'  '", "3,headcount,错误行号", "2,jobTitle,非差异字段"})
    void rejectsInvalidBindingOrBlankBasis(int row, String field, String basis) {
        assertStatus(HttpStatus.UNPROCESSABLE_ENTITY, () -> confirmations.replace(jwt, scope, preview.id, 1,
                Collections.singletonList(new Confirmation(row, field, basis))));
        assertThat(batches.findBatch(scope, preview.id)).get().extracting(batch -> batch.revision).isEqualTo(1L);
    }

    // Verifies: [AC-21] [AC-25].
    @Test
    @DisplayName("AC-21/25 两页面使用同一旧修订号时只有首次核验生效，撤权阻止后续核验")
    void deniesStalePagesAndCurrentAuthorizationFailures() {
        Confirmation headcount = new Confirmation(2, "headcount", "核对招聘人数");
        assertThat(confirmations.replace(jwt, scope, preview.id, 1, Collections.singletonList(headcount)).revision).isEqualTo(2);
        assertStatus(HttpStatus.CONFLICT, () -> confirmations.replace(jwt, scope, preview.id, 1, Collections.emptyList()));
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization).check(jwt, Long.toString(scope), CONFIRM);
        assertStatus(HttpStatus.FORBIDDEN, () -> confirmations.replace(jwt, scope, preview.id, 2, Collections.emptyList()));
        assertThat(batches.findBatch(scope, preview.id)).get().extracting(batch -> batch.revision).isEqualTo(2L);
    }

    // Verifies: [AC-25] [INV-01].
    @Test
    @DisplayName("AC-25 来源限制隐藏待核验字段时拒绝保存依据")
    void cannotConfirmAFieldOutsideItsCurrentDisplayPermission() {
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_REMOVE(display_fields, "
                + "JSON_UNQUOTE(JSON_SEARCH(display_fields,'one','headcount'))) WHERE scope_id=? AND source_id=201", scope);
        assertStatus(HttpStatus.FORBIDDEN, () -> confirmations.replace(jwt, scope, preview.id, 1,
                Collections.singletonList(new Confirmation(2, "headcount", "不可见"))));
        assertThat(batches.findBatch(scope, preview.id)).get().extracting(batch -> batch.revision).isEqualTo(1L);
    }

    // Implements: [AC-21] [AC-25] [AC-30]
    @Test
    @DisplayName("AC-25 整组替换须核对全部差异的权限，拒绝后原依据、状态及修订号保持原值")
    void requiresPermissionForTheEntireReplacement() {
        Confirmation education = new Confirmation(2, "education", "核对学历");
        confirmations.replace(jwt, scope, preview.id, 1, Collections.singletonList(education));
        List<FieldChange> before = batches.findChanges(scope, preview.id);
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_REMOVE(display_fields, "
                + "JSON_UNQUOTE(JSON_SEARCH(display_fields,'one','education'))) WHERE scope_id=? AND source_id=201", scope);
        assertStatus(HttpStatus.FORBIDDEN, () -> confirmations.replace(jwt, scope, preview.id, 2,
                Collections.singletonList(new Confirmation(2, "headcount", "核对人数"))));
        assertThat(batches.findChanges(scope, preview.id)).usingRecursiveComparison().isEqualTo(before);
        assertThat(batches.findBatch(scope, preview.id)).get().extracting(b -> b.revision, b -> b.status)
                .containsExactly(2L, "REVIEW_REQUIRED");
    }

    // Implements: [AC-21] [AC-30]
    @Test
    @DisplayName("AC-21/30 补齐其余差异后可查沿用的原核验人及依据")
    void completingAnotherFieldPreservesOriginalConfirmation() {
        Confirmation count = new Confirmation(2, "headcount", "核对人数");
        confirmations.replace(jwt, scope, preview.id, 1, Collections.singletonList(count));
        Jwt colleague = Jwt
                .withTokenValue("synthetic").header("alg", "RS256").subject("10102").build();
        confirmations.replace(colleague, scope, preview.id, 2,
                Arrays.asList(count, new Confirmation(2, "education", "核对学历")));
        assertThat(batches.findChanges(scope, preview.id)).extracting(c -> c.confirmedBy)
                .containsExactly(10102L, 10101L);
    }

    private static void assertStatus(HttpStatus status, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatus()).isEqualTo(status));
    }
}
