package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static com.yt.data.security.AuthorizationClient.Action.CONFIRM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConfirmationControllerTest extends ReviewImportApiTestSupport {
    private JsonNode examples;
    private String review;

    @BeforeEach
    void createsAPreviewWithTwoDifferences() throws Exception {
        seed("first");
        ((ObjectNode) reviewFixture.required("rows").required("headcountChange")).put("education", "研究生");
        review = historicalPreview("headcountChange");
        examples = contract("confirmations.json");
    }

    // Verifies: [AC-21] [AC-22] [AC-25]
    @Test
    @DisplayName("AC-21/22 可部分核验、补齐并撤回，批次行读取获准差异与服务端核验信息")
    void supportsPartialAndFullReplacementsAndPublishesTheApprovedProjection() throws Exception {
        JsonNode partial = replace(review, examples.required("partialRequest").toString(), status().isOk());
        assertThat(partial.required("status").textValue()).isEqualTo("REVIEW_REQUIRED");
        assertThat(partial.required("revision").textValue()).isEqualTo("2");
        JsonNode changes = rows(review).get(0).required("changes");
        assertThat(changes).hasSize(2);
        assertThat(changes.get(0).required("confirmation").isNull()).isTrue();
        JsonNode headcount = changes.get(1);
        ObjectNode expected = examples.required("headcountChange").deepCopy();
        String time = headcount.required("confirmation").required("confirmedAt").textValue();
        assertThat(Instant.parse(time)).isNotNull();
        ((ObjectNode) expected.required("confirmation")).put("confirmedAt", time);
        assertThat(headcount).isEqualTo(expected);

        JsonNode full = replace(review, examples.required("completeRequest").toString(), status().isOk());
        assertThat(full.required("status").textValue()).isEqualTo("READY");
        assertThat(full.required("revision").textValue()).isEqualTo("3");
        JsonNode withdrawn = replace(review, examples.required("withdrawRequest").toString(), status().isOk());
        assertThat(withdrawn.required("status").textValue()).isEqualTo("REVIEW_REQUIRED");
        assertThat(withdrawn.required("revision").textValue()).isEqualTo("4");
    }

    // Verifies: [AC-21] [AC-25]
    @ParameterizedTest(name = "AC-21/25 客户端只能填写行、字段和依据，不接受 {0}")
    @ValueSource(strings = {"confirmedBy", "confirmedAt", "proposedValue"})
    void rejectsClientSuppliedActorTimeOrValue(String extra) throws Exception {
        ObjectNode request = examples.required("partialRequest").deepCopy();
        ((ObjectNode) request.required("confirmations").get(0)).put(extra, "客户端输入");
        assertThat(replace(review, request.toString(), status().isBadRequest()).required("code").textValue()).isEqualTo("BAD_REQUEST");
        assertThat(batch(review).required("revision").textValue()).isEqualTo("1");
    }

    // Verifies: [AC-21] [AC-22] [AC-25]
    @Test
    @DisplayName("AC-21/22/25 按契约返回 403、404、409 和 422，拒绝时不泄露批次 ID")
    void mapsDenialMissingStaleAndInvalidBinding() throws Exception {
        String request = examples.required("partialRequest").toString();
        assertThat(replace(Long.toString(Long.MAX_VALUE), request, status().isNotFound()).has("batchId")).isFalse();
        ObjectNode invalid = examples.required("partialRequest").deepCopy();
        ((ObjectNode) invalid.required("confirmations").get(0)).put("rowNumber", 99);
        assertThat(replace(review, invalid.toString(), status().isUnprocessableEntity()).required("code").textValue())
                .isEqualTo("UNPROCESSABLE_ENTITY");
        replace(review, request, status().isOk());
        assertThat(replace(review, request, status().isConflict()).required("code").textValue()).isEqualTo("BATCH_REVISION_CONFLICT");
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization).check(any(), eq(Long.toString(scopeId)), eq(CONFIRM));
        JsonNode denied = replace(review, examples.required("completeRequest").toString(), status().isForbidden());
        assertThat(denied.has("batchId")).isFalse();
        assertThat(denied.required("issues")).isEmpty();
    }

    // Verifies: [AC-21] [AC-25] [INV-01]. A later source restriction also applies to already saved confirmations.
    @Test
    @DisplayName("AC-21/25 撤掉依据展示权后仍可读取获准差异，撤掉字段展示权则隐藏该差异")
    void filtersStoredConfirmationsAndValuesUsingCurrentSourcePermissions() throws Exception {
        replace(review, examples.required("partialRequest").toString(), status().isOk());
        assertThat(rows(review).get(0).required("changes").get(1).required("confirmation").isObject()).isTrue();
        hideField("confirmationBasis");

        JsonNode retained = rows(review).get(0).required("changes").get(1);
        assertThat(retained.required("previousValue").textValue()).isEqualTo("3");
        assertThat(retained.required("confirmation").isNull()).isTrue();

        hideField("headcount");
        JsonNode visible = rows(review).get(0).required("changes");
        assertThat(visible).hasSize(1);
        assertThat(visible.get(0).required("field").textValue()).isEqualTo("education");
    }

    @Test
    @DisplayName("AC-24 核验依据含超出留存范围的联系行时整组退回，可更正后重提")
    @ExtendWith(OutputCaptureExtension.class)
    void rejectsContactInformationBeforeSavingAnyConfirmation(CapturedOutput logs) throws Exception {
        ObjectNode request = examples.required("completeRequest").deepCopy();
        request.put("revision", "1");
        ObjectNode item = (ObjectNode) request.required("confirmations").get(1);
        item.put("basis", "已核对学历\r\n联系：private@example.test");
        JsonNode error = replace(review, request.toString(), status().isUnprocessableEntity());
        assertThat(error.at("/issues/0/rowNumber").intValue()).isEqualTo(2);
        assertThat(error.at("/issues/0/field").textValue()).isEqualTo("education");
        assertThat(error.toString()).doesNotContain("private@example.test");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_field_change WHERE scope_id=? AND batch_id=? "
                + "AND basis IS NOT NULL", Integer.class, scopeId, review)).isZero();
        assertThat(batch(review).required("revision").textValue()).isEqualTo("1");
        assertThat(logs.getAll()).doesNotContain("private@example.test");
        item.put("basis", "已核对学历");
        assertThat(replace(review, request.toString(), status().isOk()).required("status").textValue()).isEqualTo("READY");
    }

    @Test
    @DisplayName("AC-24 历史受限核验依据在结果中隐藏，当前批次更正依据后可提交")
    void requiresCorrectionOfPreviouslyStoredContactInformation() throws Exception {
        ObjectNode complete = examples.required("completeRequest").deepCopy();
        complete.put("revision", "1");
        replace(review, complete.toString(), status().isOk());
        jdbc.update("UPDATE import_field_change SET basis=? WHERE scope_id=? AND batch_id=? AND field_code='education'",
                "已核对\n联系：legacy@example.test", scopeId, review);
        assertThat(rows(review).toString()).doesNotContain("legacy@example.test");
        JsonNode error = submit(review, "2", status().isUnprocessableEntity());
        assertThat(error.at("/issues/0/field").textValue()).isEqualTo("education");
        assertThat(batch(review).required("revision").textValue()).isEqualTo("2");
        complete.put("revision", "2");
        replace(review, complete.toString(), status().isOk());
        submit(review, "3", status().isOk());
    }

    private void hideField(String field) {
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_REMOVE(display_fields, "
                + "JSON_UNQUOTE(JSON_SEARCH(display_fields,'one',?))) WHERE scope_id=? AND source_id=201", field, scopeId);
    }
}
