package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportQueryControllerTest extends ImportApiTestSupport {
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 26, 1, 30);
    @Autowired ImportBatchMapper batchMapper;

    // Implements: [REQ-02] [AC-02] [AC-25]
    @Test
    @DisplayName("AC-02/AC-25 只统计可见批次，再按创建时间和 ID 倒序分页")
    void filtersWholeBatchesBeforeCountingAndPagination() throws Exception {
        long older = saveBatch(TIME.minusHours(1), "READY");
        saveRow(older, 2, 201L, "{}", "INSERT");
        long firstTie = saveBatch(TIME, "READY");
        saveRow(firstTie, 2, 201L, "{}", "INSERT");
        long secondTie = saveBatch(TIME, "READY");
        saveRow(secondTie, 2, 201L, "{}", "INSERT");
        long hidden = saveBatch(TIME.plusHours(1), "READY");
        saveRow(hidden, 2, 203L, "{}", "INSERT");
        hideSource();

        for (int index = 0; index < 3; index++) {
            long expected = new long[]{secondTie, firstTie, older}[index];
            JsonNode page = body(mvc.perform(get(batches()).param("page", Integer.toString(index + 1))
                    .param("size", "1").with(jwt())).andExpect(status().isOk()).andReturn());
            assertThat(page.get("total").asInt()).isEqualTo(3);
            assertThat(page.get("page").asInt()).isEqualTo(index + 1);
            assertThat(page.get("size").asInt()).isEqualTo(1);
            assertThat(page.get("items").size()).isEqualTo(1);
            assertThat(page.get("items").get(0).get("id").textValue()).isEqualTo(Long.toString(expected));
        }
    }

    // Implements: [REQ-02] [INV-01] [AC-02] [AC-24] [AC-25]
    @Test
    @DisplayName("AC-02/AC-24/AC-25 混合批次只显示获准行、字段、出处及计数")
    void projectsOnlyTheVisiblePartOfAMixedBatch() throws Exception {
        long batch = saveBatch(TIME, "READY");
        saveRow(batch, 4, 201L, "{\"companyName\":\"合成企业乙\",\"jobTitle\":\"数据整理助理\"}", "INSERT");
        saveRow(batch, 3, 203L, "{\"companyName\":\"受限企业\"}", "INSERT");
        saveRow(batch, 2, 201L, "{\"companyName\":\"合成企业甲\",\"jobTitle\":\"数据分析助理\","
                + "\"headcount\":\"900719925474099312345\",\"publishedOn\":\"2026-11-25\","
                + "\"descriptionExcerpt\":\"统计分析\",\"skillRequirements\":\"统计分析\",\"salary\":\"受限薪资\"}",
                "INSERT");
        hideSource();
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY('companyName','jobTitle','headcount',"
                + "'publishedOn','descriptionExcerpt','skillRequirements','sourceChannel','obtainedAt','provenance') "
                + "WHERE scope_id=? AND source_id=201", scopeId);

        String url = batches() + "/" + batch;
        JsonNode detail = body(mvc.perform(get(url).with(jwt())).andExpect(status().isOk()).andReturn());
        assertThat(detail.get("counts").get("insert").asInt()).isEqualTo(2);
        assertThat(detail.get("id").textValue()).isEqualTo(Long.toString(batch));
        JsonNode rows = body(mvc.perform(get(url + "/rows").param("page", "1").param("size", "20").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(rows).isEqualTo(contract("rows.json"));
        JsonNode next = body(mvc.perform(get(url + "/rows").param("page", "2").param("size", "1").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(next.get("total").asInt()).isEqualTo(2);
        assertThat(next.get("items").get(0).get("rowNumber").asInt()).isEqualTo(4);
    }

    // Implements: [REQ-01] [INV-01] [AC-25]
    @Test
    @DisplayName("AC-25 受限、旧数据来源未判明和不存在的批次具有相同 404")
    void treatsHiddenAndAbsentBatchesIndistinguishably() throws Exception {
        long hidden = saveBatch(TIME, "READY");
        saveRow(hidden, 2, 203L, "{\"companyName\":\"受限企业\"}", "INSERT");
        long legacy = saveBatch(TIME, "REJECTED");
        saveRow(legacy, 2, null, "{}", null);
        hideSource();
        for (String suffix : new String[]{"", "/rows?page=1&size=1"}) {
            ObjectNode absent = notFound(Long.MAX_VALUE, suffix);
            assertThat(notFound(hidden, suffix)).isEqualTo(absent);
            assertThat(notFound(legacy, suffix)).isEqualTo(absent);
        }
    }

    // Implements: [REQ-02] [AC-18] [AC-25]
    @Test
    @DisplayName("AC-18/AC-25 确实漏填来源的受控诊断可从 422 批次 ID 查询")
    void showsOnlyTheSafeDiagnosticsForAConfirmedMissingSource() throws Exception {
        String csv = new String(fixture("valid.csv").getBytes(), StandardCharsets.UTF_8)
                .replace("合成招聘公告甲,", ",");
        JsonNode rejection = body(mvc.perform(multipart(batches()).file(new MockMultipartFile("file", "missing.csv",
                "text/csv", csv.getBytes(StandardCharsets.UTF_8))).with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isUnprocessableEntity()).andReturn());
        String batchUrl = batches() + "/" + rejection.get("batchId").textValue();
        JsonNode rows = body(mvc.perform(get(batchUrl + "/rows").param("page", "1").param("size", "20").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(rows.get("total").asInt()).isEqualTo(2);
        for (JsonNode row : rows.get("items")) {
            assertThat(row.get("fields").isEmpty()).isTrue();
            assertThat(row.get("sources").isEmpty()).isTrue();
            assertThat(row.get("issues").get(0).get("field").textValue()).isEqualTo("sourceChannel");
        }
    }

    // Implements: [REQ-01] [AC-25]
    @Test
    @DisplayName("AC-25 明确请求范围无权时，列表、详情和行均返回 403")
    void deniesAnExplicitOutOfScopeRequestBeforeReadingABatch() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization)
                .check(any(), eq("102"), eq(QUERY_RESULT));
        for (String suffix : new String[]{"?page=1&size=1", "/42", "/42/rows?page=1&size=1"}) {
            JsonNode denial = body(mvc.perform(get(path(102) + suffix).with(jwt()))
                    .andExpect(status().isForbidden()).andReturn());
            assertThat(denial.has("batchId")).isFalse();
            assertThat(denial.get("code").textValue()).isEqualTo("FORBIDDEN");
        }
    }

    // Implements: [REQ-02] [AC-02]
    @ParameterizedTest(name = "AC-02 非法分页 {0} 返回 400")
    @ValueSource(strings = {"?page=0&size=1", "?page=1&size=0", "?page=1&size=101", "?page=1&size=x", "?page=1"})
    void rejectsInvalidPages(String query) throws Exception {
        for (String suffix : new String[]{query, "/42/rows" + query}) {
            JsonNode error = body(mvc.perform(get(batches() + suffix).with(jwt()))
                    .andExpect(status().isBadRequest()).andReturn());
            assertThat(error.get("code").textValue()).isEqualTo("BAD_REQUEST");
        }
    }

    private ObjectNode notFound(long batch, String suffix) throws Exception {
        JsonNode response = body(mvc.perform(get(batches() + "/" + batch + suffix).with(jwt()))
                .andExpect(status().isNotFound()).andReturn());
        assertThat(response).isNotNull();
        assertThat(response.isObject()).isTrue();
        ObjectNode error = (ObjectNode) response;
        assertThat(error.has("batchId")).isFalse();
        assertThat(error.get("code").textValue()).isEqualTo("NOT_FOUND");
        assertThat(error.remove("requestId").textValue()).isNotBlank();
        return error;
    }

    private long saveBatch(LocalDateTime created, String status) {
        Batch batch = new Batch();
        batch.scopeId = scopeId;
        batch.uploadedBy = 10101;
        batch.fileDigest = new byte[32];
        batch.status = status;
        batch.revision = 1;
        batch.createdAt = created;
        batch.completedAt = "REJECTED".equals(status) ? created : null;
        batch.issues = "[]";
        assertThat(batchMapper.insertBatch(batch)).isEqualTo(1);
        return batch.id;
    }

    private void saveRow(long batchId, int number, Long sourceId, String fields, String action) {
        Row row = new Row();
        row.scopeId = scopeId;
        row.batchId = batchId;
        row.rowNumber = number;
        row.sourceId = sourceId;
        row.obtainedAt = sourceId == null ? null : TIME;
        row.provenance = sourceId == null ? null : "获准出处";
        row.originalUrl = sourceId == null ? null : "https://example.test/private";
        row.fields = fields;
        row.action = action;
        row.issues = sourceId == null
                ? "[{\"severity\":\"ERROR\",\"code\":\"INVALID_FIELD\",\"field\":\"sourceChannel\","
                + "\"message\":\"来源渠道必填\"}]"
                : "[]";
        assertThat(batchMapper.insertRow(row)).isEqualTo(1);
    }

    private void hideSource() {
        jdbc.update("UPDATE scope_source_policy SET display_fields='[]' WHERE scope_id=? AND source_id=203", scopeId);
    }
}
