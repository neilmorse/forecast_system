package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportDecisionContractTest extends ReviewImportApiTestSupport {
    // Verifies: [AC-19] [INV-07].
    @Test
    @DisplayName("AC-19 重传和重提成功文件均 200 并返回原批次，其他文件新建批次")
    void distinguishesNewPreviewFromReplay() throws Exception {
        MockMultipartFile original = uploadFile("first");
        String id = Long.toString(historicalPreview(original));
        JsonNode result = submit(id, "1", status().isOk());
        assertThat(result.required("status").textValue()).isEqualTo("COMMITTED");
        assertThat(upload(original, status().isOk())).isEqualTo(result);
        assertThat(submit(id, "1", status().isOk())).isEqualTo(result);
        assertThat(upload(uploadFile("firstNewEvidence"), status().isCreated()).required("id").textValue()).isNotEqualTo(id);
    }

    // Verifies: [AC-22] [INV-07].
    @Test
    @DisplayName("AC-22 未核验提交返回 422、可见批次与行级码，并可分页核对退回结果")
    void returnsTheUnconfirmedRejectionAndItsPersistedIssue() throws Exception {
        seed("first");
        String id = historicalPreview("educationMissing", "headcountChange");
        JsonNode rejected = submit(id, "1", status().isUnprocessableEntity());
        assertError(rejected, "unconfirmed", id);
        assertThat(rows(id).get(1).required("issues")).isEqualTo(rejected.required("issues"));
        assertNoEffectiveRows(id);
    }

    // Verifies: [AC-26] [AC-25] [INV-01]
    @Test
    @DisplayName("AC-26/25 历史预览冲突定位两行，撤掉展示权后不披露问题或批次 ID")
    void returnsConflictIssuesOnlyForAVisibleBatch() throws Exception {
        MockMultipartFile conflict = uploadFile("first", "conflictingHeadcount");
        String id = Long.toString(historicalPreview(conflict));
        JsonNode rejected = submit(id, "1", status().isUnprocessableEntity());
        assertError(rejected, "conflict", id);
        assertThat(rows(id).get(0).required("issues").get(0)).isEqualTo(rejected.required("issues").get(0));
        assertThat(rows(id).get(1).required("issues").get(0)).isEqualTo(rejected.required("issues").get(1));
        assertNoEffectiveRows(id);

        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=201", scopeId);
        JsonNode hidden = submit(id, "1", status().isNotFound());
        assertThat(hidden.has("batchId")).isFalse();
        assertThat(hidden.required("issues")).isEmpty();
    }

    // Verifies: [AC-19] [AC-20] [AC-21] [AC-25]
    @Test
    @DisplayName("AC-19/20/21 混合生效计数及分页获准核验依据、警告与共享样例一致")
    void retainsApprovedEvidenceAndWarningsInCommittedRows() throws Exception {
        seed("first", "educationMissing");
        String id = historicalPreview("headcountChange", "educationMissing", "differentIdentifiers", "missingIdentifiers");
        JsonNode confirmations = contract("confirmations.json");
        replace(id, confirmations.required("partialRequest").toString(), status().isOk());
        JsonNode result = submit(id, "2", status().isOk());
        JsonNode examples = contract("review-result.json");
        ObjectNode expected = examples.required("mixedCommitted").deepCopy();
        for (String key : new String[]{"id", "scopeId", "createdAt", "completedAt"}) {
            expected.set(key, result.required(key));
        }
        expected.putNull("fileName");
        expected.set("processedAt", result.required("completedAt"));
        assertThat(result).isEqualTo(expected);

        JsonNode items = rows(id);
        JsonNode change = items.get(0).required("changes").get(0);
        ObjectNode expectedChange = confirmations.required("headcountChange").deepCopy();
        String time = change.required("confirmation").required("confirmedAt").textValue();
        assertThat(Instant.parse(time)).isNotNull();
        ((ObjectNode) expectedChange.required("confirmation")).put("confirmedAt", time);
        assertThat(change).isEqualTo(expectedChange);
        assertThat(items.get(2).required("warnings").get(0)).isEqualTo(examples.required("possibleDuplicate"));
        assertThat(items.get(3).required("warnings").get(0)).isEqualTo(examples.required("missingIdentifiers"));
    }

    private void assertError(JsonNode actual, String example, String id) throws Exception {
        ObjectNode expected = contract("review-result.json").required(example).deepCopy();
        assertThat(actual.required("requestId").textValue()).isNotBlank();
        expected.put("batchId", id);
        expected.set("requestId", actual.required("requestId"));
        assertThat(actual).isEqualTo(expected);
    }

    private void assertNoEffectiveRows(String id) throws Exception {
        JsonNode result = batch(id);
        assertThat(result.required("status").textValue()).isEqualTo("REJECTED");
        for (String action : new String[]{"insert", "update", "skip"}) {
            assertThat(result.required("counts").required(action).intValue()).isZero();
        }
    }
}
