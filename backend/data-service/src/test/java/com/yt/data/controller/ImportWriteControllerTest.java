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
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.yt.data.security.AuthorizationClient.Action.UPLOAD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportWriteControllerTest extends ImportApiTestSupport {
    // Implements: [REQ-02] [AC-19] [AC-24] [AC-25] [AC-27]
    @ParameterizedTest(name = "AC-24/27 {0} 建立待确认映射批次，保存列位置及获准示例，零行预览和正式写入")
    @ValueSource(strings = {"standard.csv", "standard.xlsx", "aliases.csv", "aliases.xlsx"})
    void createsMappingRequiredBatch(String name) throws Exception {
        JsonNode cases = json.readTree(fixture("mapping-cases.json").getBytes());
        JsonNode authorization = cases.required("authorization");
        jdbc.update("UPDATE scope_source_policy SET retain_fields=?, display_fields=? WHERE scope_id=? AND source_id=?",
                authorization.required("retainFields").toString(), authorization.required("displayFields").toString(),
                scopeId, authorization.required("sourceId").longValue());
        MockMultipartFile file = fixture(name);
        JsonNode response = upload(new MockMultipartFile("file", "C:\\fakepath\\" + name,
                file.getContentType(), file.getBytes()), 201);
        ObjectNode expected = contract("mapping-required.json").deepCopy();
        assertThat(response.required("status").textValue()).isEqualTo("MAPPING_REQUIRED");
        assertThat(response.required("id").textValue()).matches("[1-9][0-9]*");
        Instant.parse(response.required("createdAt").textValue());
        expected.set("id", response.required("id"));
        expected.put("scopeId", Long.toString(scopeId)).put("fileName", name);
        expected.set("createdAt", response.required("createdAt"));
        expected.set("processedAt", response.required("createdAt"));
        assertThat(response).isEqualTo(expected);

        Map<String, Object> batch = jdbc.queryForMap("SELECT file_name, file_digest, uploaded_by, "
                + "processed_at = created_at AS same_time FROM import_batch WHERE scope_id=? AND id=?",
                scopeId, response.required("id").textValue());
        assertThat(batch.get("file_name")).isEqualTo(name);
        assertThat((byte[]) batch.get("file_digest")).containsExactly(MessageDigest.getInstance("SHA-256").digest(file.getBytes()));
        assertThat(batch.get("uploaded_by")).isEqualTo(10101L);
        assertThat(((Number) batch.get("same_time")).intValue()).isOne();

        List<Map<String, Object>> columns = jdbc.queryForList("SELECT source_index, source_name, target_field, "
                + "match_method, confirmed+0 AS saved, samples FROM import_column_mapping WHERE scope_id=? ORDER BY source_index", scopeId);
        boolean aliases = name.startsWith("aliases");
        JsonNode dictionary = cases.required("columns");
        Map<String, String> standardTargets = new HashMap<>();
        dictionary.required("standard").forEach(column -> standardTargets.put(column.required("sourceName").textValue(),
                column.required("targetField").textValue()));
        JsonNode headers = dictionary.required(aliases ? "aliases" : "standard");
        assertThat(columns).hasSize(headers.size());
        for (int index = 0; index < headers.size(); index++) {
            Map<String, Object> column = columns.get(index);
            String header = headers.get(index).required("sourceName").textValue();
            String target = standardTargets.get(header);
            assertThat(((Number) column.get("source_index")).intValue()).isEqualTo(index + 1);
            assertThat(column.get("source_name")).isEqualTo(header);
            assertThat(column.get("target_field")).isEqualTo(target);
            assertThat(column.get("match_method")).isEqualTo(target == null ? "UNMATCHED" : "SAME_NAME");
            assertThat(((Number) column.get("saved")).intValue()).isZero();
            JsonNode samples = json.readTree((String) column.get("samples"));
            if (aliases) {
                assertThat(samples.isArray() && samples.isEmpty()).isTrue();
            }
            if (!aliases && "workCity".equals(target)) {
                assertThat(samples.get(0).required("value").textValue()).isEqualTo("宁波市");
            }
            if (!aliases && index == 0) {
                assertThat(samples.get(0).required("sourceId").asLong()).isEqualTo(201);
                assertThat(samples.get(0).required("value").textValue()).isEqualTo("合成设备公司");
            }
        }
        for (String table : new String[]{"import_row", "import_field_change", "recruitment_publication", "publication_source",
                "publication_identifier", "successful_import"}) {
            assertThat(count(table)).as(table).isZero();
        }
    }

    // Implements: [INV-01] [AC-24] [AC-27]
    @Test
    @DisplayName("AC-24/27 未获准基本名和表头留空，重名源列按位置保留，来源不明时示例为空")
    void withholdsUnapprovedNamesAndUnknownSourceSamples() throws Exception {
        JsonNode response = upload(csv("private.csv", "联系方式,地点,地点\nprivate@example.test,甲,乙"), 201);
        assertThat(response.required("fileName").isNull()).isTrue();
        assertThat(jdbc.queryForObject("SELECT file_name FROM import_batch WHERE scope_id=?", String.class, scopeId)).isNull();
        assertThat(jdbc.queryForList("SELECT source_name FROM import_column_mapping WHERE scope_id=? ORDER BY source_index",
                String.class, scopeId)).containsExactly(null, "地点", "地点");
        assertThat(jdbc.queryForList("SELECT samples FROM import_column_mapping WHERE scope_id=?", String.class, scopeId))
                .containsOnly("[]");
    }

    // Implements: [INV-01] [AC-24] [AC-25]
    @Test
    @DisplayName("AC-24/25 仅留存可展示的脱敏示例，逐行拒绝未获准取得的来源")
    void enforcesSourceUsesOnEveryIdentifiedRow() throws Exception {
        String header = "来源渠道,岗位描述,薪资,地区\n";
        String row = "合成岗位证据来源,\"技能：统计分析\n联系：private@example.test\",面议,华东\n";
        upload(csv("standard.csv", header + row), 201);
        List<String> samples = jdbc.queryForList("SELECT samples FROM import_column_mapping WHERE scope_id=? ORDER BY source_index",
                String.class, scopeId);
        assertThat(json.readTree(samples.get(1)).get(0).required("value").textValue()).isEqualTo("统计分析");
        assertThat(samples.subList(2, 4)).containsOnly("[]");
        assertPublicError(upload(csv("standard.csv", header + row + "合成禁止新取得来源,,,\n"), 403), "FORBIDDEN");
        assertThat(count("import_batch")).isOne();
    }

    // Implements: [AC-19] [AC-25]
    @Test
    @DisplayName("AC-19/25 同范围成功文件返回原批次；撤销来源取得许可后拒绝重放")
    void replaysSuccessfulFileOnlyWhileAuthorized() throws Exception {
        MockMultipartFile file = fixture("valid.csv");
        long original = historicalPreview(file);
        mvc.perform(post(batches() + "/" + original + "/submit").with(jwt().jwt(token -> token.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"1\"}")).andExpect(status().isOk());
        int publications = count("recruitment_publication");
        JsonNode replay = upload(file, 200);
        assertThat(replay.required("id").textValue()).isEqualTo(Long.toString(original));
        assertThat(replay.required("status").textValue()).isEqualTo("COMMITTED");
        assertThat(replay.required("counts").required("insert").intValue()).isEqualTo(publications);
        assertThat(replay.path("processedAt")).isEqualTo(replay.required("completedAt"));
        jdbc.update("UPDATE scope_source_policy SET can_acquire=0 WHERE scope_id=?", scopeId);
        assertPublicError(upload(file, 403), "FORBIDDEN");
        assertThat(count("import_batch")).isOne();
        assertThat(count("recruitment_publication")).isEqualTo(publications);
    }

    // Implements: [AC-25] [INV-07]
    @Test
    @DisplayName("AC-25 有界读取后复核上传授权，撤权返回 403 并保持零写入")
    void rechecksUploadAuthorizationBeforeWriting() throws Exception {
        doNothing().doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization)
                .check(any(), eq(Long.toString(scopeId)), eq(UPLOAD));
        assertPublicError(upload(fixture("valid.csv"), 403), "FORBIDDEN");
        assertThat(count("import_batch")).isZero();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE scope_id=?", Integer.class, scopeId);
    }

    private JsonNode upload(MockMultipartFile file, int expectedStatus) throws Exception {
        return body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().is(expectedStatus)).andReturn());
    }

    private static MockMultipartFile csv(String name, String content) {
        return new MockMultipartFile("file", name, "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    // Implements: [REQ-01] [INV-01] [AC-25]
    @Test
    @DisplayName("AC-25 按 ID 提交不可见批次与不存在批次均返回 404")
    void cannotDetectAHiddenBatchBySubmittingItsId() throws Exception {
        jdbc.update("UPDATE scope_source_policy SET retain_fields='[]', display_fields='[]' WHERE scope_id=? AND source_id=201",
                scopeId);
        long hidden = historicalPreview(fixture("valid.csv"));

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
        assertThat(count("import_batch")).isZero();
        assertThat(count("import_column_mapping")).isZero();
    }

    // Verifies: [REQ-02] [AC-23] [AC-25].
    @Test
    @DisplayName("AC-23/25 旧修订号返回 409 修订冲突及可见批次 ID")
    void returnsTheStableRevisionConflictCode() throws Exception {
        String id = Long.toString(historicalPreview(fixture("valid.csv")));
        JsonNode actual = body(mvc.perform(post(batches() + "/" + id + "/submit")
                .with(jwt().jwt(token -> token.subject("10101"))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"revision\":\"2\"}")).andExpect(status().isConflict()).andReturn());
        ObjectNode expected = contract("preview-stale.json").required("staleRevision").deepCopy();
        expected.put("batchId", id);
        assertThat(actual.get("requestId").textValue()).isNotBlank();
        expected.set("requestId", actual.get("requestId"));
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
