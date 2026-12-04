package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;

import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PreviewConflictControllerTest extends ReviewImportApiTestSupport {
    // Verifies: [REQ-02] [AC-23] [AC-25] [INV-07].
    @Test
    @DisplayName("AC-23 预览后发布变化返回 409，整批退回结果可查询")
    void returnsAStalePreviewConflictAfterPersistingTheRejection() throws Exception {
        seed("first");
        String id = upload(uploadFile("firstNewEvidence", "missingIdentifiers"), status().isCreated()).required("id").textValue();
        JsonNode change = confirmHeadcountChange();
        assertThat(submit(change.required("id").textValue(), change.required("revision").textValue(), status().isOk())
                .required("status").textValue()).isEqualTo("COMMITTED");

        assertConflict(id, "1", "stalePreview");

        JsonNode rejected = batch(id);
        assertThat(rejected.required("status").textValue()).isEqualTo("REJECTED");
        assertThat(Instant.parse(rejected.required("completedAt").textValue())).isNotNull();
        for (String action : new String[]{"insert", "update", "skip"}) {
            assertThat(rejected.required("counts").required(action).intValue()).isZero();
        }
    }

    // Verifies: [AC-21] [AC-23] [AC-25].
    @Test
    @DisplayName("AC-23 旧页面提交返回 409，刷新后可继续核对并提交当前批次")
    void returnsARevisionConflictAndKeepsTheCurrentBatchAvailable() throws Exception {
        seed("first");
        JsonNode ready = confirmHeadcountChange();
        String id = ready.required("id").textValue();

        assertConflict(id, "1", "staleRevision");

        JsonNode refreshed = batch(id);
        assertThat(refreshed).isEqualTo(ready);
        assertThat(submit(id, refreshed.required("revision").textValue(), status().isOk())
                .required("status").textValue()).isEqualTo("COMMITTED");
    }

    // Verifies: [REQ-01] [AC-25] [INV-01].
    @ParameterizedTest(name = "AC-25 {0} 响应隐藏受限批次的标识与存在性")
    @EnumSource(value = HttpStatus.class, names = {"FORBIDDEN", "NOT_FOUND"})
    void protectsTheBatchIdWhenAuthorizationOrSourceVisibilityIsMissing(HttpStatus denied) throws Exception {
        seed("first");
        String id = confirmHeadcountChange().required("id").textValue();
        if (denied == HttpStatus.FORBIDDEN) {
            doThrow(new ResponseStatusException(denied)).when(authorization).check(any(), eq(Long.toString(scopeId)), eq(SUBMIT));
        } else {
            assertThat(jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=201",
                    scopeId)).isEqualTo(1);
        }
        String requestId = "00000000-0000-4000-8000-000000000001";
        ResultMatcher expected = status().is(denied.value());

        JsonNode known = submitWithRequestId(id, "1", requestId, expected);
        JsonNode missing = submitWithRequestId(Long.toString(Long.MAX_VALUE), "1", requestId, expected);

        assertThat(known).isEqualTo(missing);
        assertThat(known.required("code").textValue()).isEqualTo(denied.name());
        assertThat(known.required("requestId").textValue()).isEqualTo(requestId);
        assertThat(known.has("batchId")).isFalse();
        assertThat(known.required("issues")).isEmpty();
    }

    private JsonNode confirmHeadcountChange() throws Exception {
        String id = upload(uploadFile("headcountChange"), status().isCreated()).required("id").textValue();
        JsonNode request = contract("confirmations.json").required("partialRequest");
        JsonNode ready = replace(id, request.toString(), status().isOk());
        assertThat(ready.required("status").textValue()).isEqualTo("READY");
        assertThat(ready.required("revision").textValue()).isEqualTo("2");
        return ready;
    }

    private void assertConflict(String id, String revision, String example) throws Exception {
        ObjectNode expected = contract("preview-stale.json").required(example).deepCopy();
        expected.put("batchId", id);
        JsonNode actual = submitWithRequestId(id, revision, expected.required("requestId").textValue(), status().isConflict());
        assertThat(actual).isEqualTo(expected);
    }

    private JsonNode submitWithRequestId(String id, String revision, String requestId, ResultMatcher expected) throws Exception {
        return body(mvc.perform(post(batches() + "/" + id + "/submit").with(jwt().jwt(token -> token.subject("10101")))
                .header("X-Request-Id", requestId).contentType(MediaType.APPLICATION_JSON)
                .content(json.createObjectNode().put("revision", revision).toString())).andExpect(expected).andReturn());
    }
}
