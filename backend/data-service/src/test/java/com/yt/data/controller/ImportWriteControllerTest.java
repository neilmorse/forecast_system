package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import static com.yt.data.security.AuthorizationClient.Action.UPLOAD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportWriteControllerTest extends ImportApiTestSupport {
    // Implements: [REQ-02] [AC-02]
    @ParameterizedTest(name = "AC-02 {0} 上传 201，按字符串修订号提交 200，响应匹配共享契约")
    @ValueSource(strings = {"valid.csv", "valid.xlsx"})
    void uploadsAndSubmitsTheSameBatchThroughTheHttpContract(String filename) throws Exception {
        JsonNode contract = contract("batch.json");
        JsonNode ready = body(mvc.perform(multipart(batches()).file(fixture(filename))
                .with(jwt().jwt(token -> token.subject("10101")))).andExpect(status().isCreated()).andReturn());
        assertBatch(ready, contract.get("ready"));

        JsonNode committed = body(mvc.perform(post(batches() + "/" + ready.get("id").textValue() + "/submit")
                .with(jwt().jwt(token -> token.subject("10101"))).contentType(MediaType.APPLICATION_JSON)
                .content(contract.get("submitRequest").toString())).andExpect(status().isOk()).andReturn());
        assertBatch(committed, contract.get("committed"));
        assertThat(committed.get("id")).isEqualTo(ready.get("id"));
    }

    // Implements: [REQ-02] [AC-18]
    @Test
    @DisplayName("AC-18 坏表头返回 422、受控问题和可定位的批次 ID")
    void returnsTheSharedTemplateIssueForAVisibleRejectedBatch() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "bad.csv", "text/csv",
                "坏表头".getBytes(StandardCharsets.UTF_8));
        JsonNode actual = body(mvc.perform(multipart(batches()).file(file)
                .with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isUnprocessableEntity()).andReturn());

        ObjectNode expected = contract("issue.json").get("rejectedTemplate").deepCopy();
        assertThat(actual.get("batchId").textValue()).matches("[1-9][0-9]*");
        assertThat(actual.get("requestId").textValue()).isNotBlank();
        expected.set("requestId", actual.get("requestId"));
        expected.set("batchId", actual.get("batchId"));
        assertThat(actual).isEqualTo(expected);
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-18] [AC-25]
    @Test
    @DisplayName("AC-18/AC-25 真正漏填来源可定位批次，受限来源退回回执隐藏批次和问题")
    void distinguishesActualMissingSourceFromAnUnretainedSource() throws Exception {
        String file = new String(fixture("valid.csv").getBytes(), StandardCharsets.UTF_8);
        JsonNode missing = rejectedCsv(file.replace("合成招聘公告甲,", ","));
        assertThat(missing.get("batchId").textValue()).matches("[1-9][0-9]*");

        jdbc.update("UPDATE scope_source_policy SET retain_fields='[]', display_fields='[]' WHERE scope_id=? AND source_id=201",
                scopeId);
        JsonNode restricted = rejectedCsv(file);
        assertThat(restricted.has("batchId")).isFalse();
        assertThat(restricted.get("issues").isEmpty()).isTrue();
    }

    private JsonNode rejectedCsv(String text) throws Exception {
        return body(mvc.perform(multipart(batches()).file(new MockMultipartFile("file", "test.csv", "text/csv",
                text.getBytes(StandardCharsets.UTF_8))).with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isUnprocessableEntity()).andReturn());
    }

    // Implements: [REQ-01] [INV-01] [AC-25]
    @Test
    @DisplayName("AC-25 按 ID 提交不可见批次与不存在批次均返回 404")
    void cannotDetectAHiddenBatchBySubmittingItsId() throws Exception {
        jdbc.update("UPDATE scope_source_policy SET retain_fields='[]', display_fields='[]' WHERE scope_id=? AND source_id=201",
                scopeId);
        rejectedCsv(new String(fixture("valid.csv").getBytes(), StandardCharsets.UTF_8));
        long hidden = jdbc.queryForObject("SELECT id FROM import_batch WHERE scope_id=?", Long.class, scopeId);

        for (long id : new long[] {hidden, Long.MAX_VALUE}) {
            JsonNode error = body(mvc.perform(post(batches() + "/" + id + "/submit")
                    .with(jwt().jwt(token -> token.subject("10101"))).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"revision\":\"1\"}")).andExpect(status().isNotFound()).andReturn());
            assertPublicError(error, "NOT_FOUND");
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/AC-18 非法提交结构 {0} 返回 400")
    @ValueSource(strings = {"{}", "{\"revision\":1}", "{\"revision\":\"0\"}",
            "{\"revision\":\"9223372036854775808\"}", "{\"revision\":\"1\",\"uploadedBy\":\"42\"}"})
    void rejectsInvalidSubmissionBodies(String body) throws Exception {
        JsonNode error = body(mvc.perform(post(batches() + "/42/submit")
                .with(jwt().jwt(token -> token.subject("10101"))).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isBadRequest()).andReturn());
        assertPublicError(error, "BAD_REQUEST");
    }

    // Implements: [REQ-02] [AC-18] [AC-25]
    @Test
    @DisplayName("AC-18/AC-25 上传缺 file、超限、格式不支持与越权返回受控错误")
    void handlesUploadBoundaryFailuresWithoutAResourceId() throws Exception {
        assertPublicError(body(mvc.perform(multipart(batches()).with(jwt()))
                .andExpect(status().isBadRequest()).andReturn()), "BAD_REQUEST");
        assertPublicError(body(mvc.perform(multipart(batches())
                .file(new MockMultipartFile("file", "big.csv", "text/csv", new byte[1_048_577]))
                .with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isPayloadTooLarge()).andReturn()), "PAYLOAD_TOO_LARGE");
        assertPublicError(body(mvc.perform(multipart(batches())
                .file(new MockMultipartFile("file", "old.xls", "application/octet-stream", new byte[]{1}))
                .with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isUnsupportedMediaType()).andReturn()), "UNSUPPORTED_MEDIA_TYPE");
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "internal source information"))
                .when(authorization).check(any(), eq(Long.toString(scopeId)), eq(UPLOAD));
        JsonNode denied = body(mvc.perform(multipart(batches()).file(fixture("valid.csv"))
                .with(jwt().jwt(token -> token.subject("10101")))).andExpect(status().isForbidden()).andReturn());
        assertPublicError(denied, "FORBIDDEN");
        assertThat(denied.toString()).doesNotContain("internal source information");
    }

    // Verifies: [REQ-02] [AC-23] [AC-25].
    @Test
    @DisplayName("AC-23/25 旧修订号返回 409 修订冲突及可见批次 ID")
    void returnsTheStableRevisionConflictCode() throws Exception {
        JsonNode ready = body(mvc.perform(multipart(batches()).file(fixture("valid.csv"))
                .with(jwt().jwt(token -> token.subject("10101")))).andExpect(status().isCreated()).andReturn());
        JsonNode actual = body(mvc.perform(post(batches() + "/" + ready.get("id").textValue() + "/submit")
                .with(jwt().jwt(token -> token.subject("10101"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"2\"}")).andExpect(status().isConflict()).andReturn());
        ObjectNode expected = contract("preview-stale.json").required("staleRevision").deepCopy();
        expected.set("batchId", ready.required("id"));
        assertThat(actual.get("requestId").textValue()).isNotBlank();
        expected.set("requestId", actual.get("requestId"));
        assertThat(actual).isEqualTo(expected);
    }

    private void assertBatch(JsonNode actual, JsonNode example) {
        ObjectNode expected = example.deepCopy();
        assertThat(actual.get("id").textValue()).matches("[1-9][0-9]*");
        Instant.parse(actual.get("createdAt").textValue());
        expected.set("id", actual.get("id"));
        expected.put("scopeId", Long.toString(scopeId));
        expected.set("createdAt", actual.get("createdAt"));
        if (example.get("completedAt").isTextual()) {
            Instant.parse(actual.get("completedAt").textValue());
            expected.set("completedAt", actual.get("completedAt"));
        }
        assertThat(actual).isEqualTo(expected);
    }

    private static void assertPublicError(JsonNode error, String code) {
        assertThat(error.get("code").textValue()).isEqualTo(code);
        assertThat(error.get("message").textValue()).isNotBlank();
        assertThat(error.get("requestId").textValue()).isNotBlank();
        assertThat(error.get("issues").isArray()).isTrue();
        assertThat(error.has("batchId")).isFalse();
    }
}
