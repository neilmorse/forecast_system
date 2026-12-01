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
    @DisplayName("AC-19 新预览 201，重传和重提同文件均 200 并返回原批次")
    void distinguishesNewPreviewFromReplay() throws Exception {
        MockMultipartFile original = uploadFile("first");
        JsonNode preview = upload(original, status().isCreated());
        String id = preview.required("id").textValue();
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
        String id = upload(uploadFile("educationMissing", "headcountChange"), status().isCreated()).required("id").textValue();
        JsonNode rejected = submit(id, "1", status().isUnprocessableEntity());
        assertError(rejected, "unconfirmed", id);
        assertThat(rows(id).get(1).required("issues")).isEqualTo(rejected.required("issues"));
        assertNoEffectiveRows(id);
    }

    // Verifies: [AC-26] [AC-25] [INV-01]
    @Test
    @DisplayName("AC-26/25 上传冲突定位两行，撤掉展示权后不披露问题或批次 ID")
    void returnsConflictIssuesOnlyForAVisibleBatch() throws Exception {
        MockMultipartFile conflict = uploadFile("first", "conflictingHeadcount");
        JsonNode rejected = upload(conflict, status().isUnprocessableEntity());
        String id = rejected.required("batchId").textValue();
        assertError(rejected, "conflict", id);
        assertThat(rows(id).get(0).required("issues").get(0)).isEqualTo(rejected.required("issues").get(0));
        assertThat(rows(id).get(1).required("issues").get(0)).isEqualTo(rejected.required("issues").get(1));
        assertNoEffectiveRows(id);

        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=201", scopeId);
        JsonNode hidden = upload(conflict, status().isUnprocessableEntity());
        assertThat(hidden.has("batchId")).isFalse();
        assertThat(hidden.required("issues")).isEmpty();
        JsonNode missing = submit(id, "1", status().isNotFound());
        assertThat(missing.has("batchId")).isFalse();
    }

    // Verifies: [AC-19] [AC-20] [AC-21] [AC-25]
    @Test
    @DisplayName("AC-19/20/21 混合生效计数及分页获准核验依据、警告与共享样例一致")
    void retainsApprovedEvidenceAndWarningsInCommittedRows() throws Exception {
        seed("first", "educationMissing");
        String id = upload(uploadFile("headcountChange", "educationMissing", "differentIdentifiers", "missingIdentifiers"),
                status().isCreated()).required("id").textValue();
        JsonNode confirmations = contract("confirmations.json");
        replace(id, confirmations.required("partialRequest").toString(), status().isOk());
        JsonNode result = submit(id, "2", status().isOk());
        JsonNode examples = contract("review-result.json");
        ObjectNode expected = examples.required("mixedCommitted").deepCopy();
        for (String key : new String[]{"id", "scopeId", "createdAt", "completedAt"}) {
            expected.set(key, result.required(key));
        }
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
