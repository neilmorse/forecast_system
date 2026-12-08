package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.test.web.servlet.ResultMatcher;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImportQueryControllerTest extends MigratedImportHttpTestSupport {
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
        // AC-31: processing an older batch later must not move it ahead of newer batches.
        jdbc.update("UPDATE import_batch SET processed_at=? WHERE scope_id=? AND id=?", TIME.plusDays(1), scopeId, older);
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
        // Implements: [AC-29]. These legacy rows predate the assessment of analysis fields.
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
    @DisplayName("AC-18/AC-25 历史退回批次可按 ID 查询确实漏填来源的受控诊断")
    void showsOnlyTheSafeDiagnosticsForAConfirmedMissingSource() throws Exception {
        String csv = new String(fixture("valid.csv").getBytes(), StandardCharsets.UTF_8)
                .replace("合成招聘公告甲,", ",");
        long rejected = historicalPreview(new MockMultipartFile("file", "missing.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)));
        String batchUrl = batches() + "/" + rejected;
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

    // Implements: [AC-24] [AC-25] [AC-31]. Current mapping work has no effective preview rows.
    @ParameterizedTest(name = "AC-25/31 {0} 仅创建人可从最近任务打开工作页")
    @ValueSource(strings = {"MAPPING_REQUIRED", "PENDING_VALIDATION"})
    void onlyCreatorCanOpenUnpreviewedBatch(String state) throws Exception {
        long id = saveBatch(TIME, state);
        String url = batches() + "/" + id;
        JsonNode detail = read(url, "10101");
        assertThat(detail.required("status").asText()).isEqualTo(state);
        assertThat(detail.required("processedAt")).isEqualTo(detail.required("createdAt"));
        assertThat(detail.required("fileName").isNull()).isTrue();
        assertThat(read(batches() + "?page=1&size=1", "10101").at("/items/0")).isEqualTo(detail);
        assertThat(read(url + "/rows?page=1&size=1", "10101").required("total").asInt()).isZero();

        // AC-25/31: a retained row from an invalidated preview must not reopen that result.
        saveRow(id, 2, 201L, "{\"companyName\":\"合成企业甲\"}", "INSERT");
        assertThat(read(url, "10101")).isEqualTo(detail);
        assertThat(read(url + "/rows?page=1&size=1", "10101").required("items")).isEmpty();
        assertThat(read(batches() + "?page=1&size=1", "10102").required("total").asInt()).isZero();
        for (String suffix : new String[]{"", "/rows?page=1&size=1"}) {
            mvc.perform(get(url + suffix).with(jwt().jwt(t -> t.subject("10102")))).andExpect(status().isNotFound());
        }
    }

    // Implements: [AC-19] [AC-24] [AC-25] [AC-31].
    @Test
    void v006TerminalTimesAndRevokedPreviewsAreProjectedBeforePagination() throws Exception {
        String base = path(101);
        JsonNode owner = read(base + "?page=1&size=1", "10101");
        assertThat(owner.required("total").asInt()).isEqualTo(5);
        assertThat(owner.at("/items/0/id").asText()).isEqualTo("14");
        JsonNode other = read(base + "?page=1&size=1", "10102");
        assertThat(other.required("total").asInt()).isEqualTo(3);
        assertThat(other.at("/items/0/id").asText()).isEqualTo("12");
        for (String id : new String[]{"13", "14"}) {
            JsonNode pending = read(base + "/" + id, "10101");
            assertThat(pending.required("processedAt")).isEqualTo(pending.required("createdAt"));
            pending.required("counts").forEach(count -> assertThat(count.asInt()).isZero());
            assertThat(read(base + "/" + id + "/rows?page=1&size=20", "10101").required("items")).isEmpty();
            mvc.perform(get(base + "/" + id).with(jwt().jwt(t -> t.subject("10102")))).andExpect(status().isNotFound());
        }
        for (String id : new String[]{"11", "12"}) {
            JsonNode terminal = read(base + "/" + id, "10102");
            assertThat(terminal.required("fileName").isNull()).isTrue();
            assertThat(terminal.required("processedAt")).isEqualTo(terminal.required("completedAt"));
            assertThat(terminal.required("processedAt")).isNotEqualTo(terminal.required("createdAt"));
            JsonNode row = read(base + "/" + id + "/rows?page=1&size=1", "10102").at("/items/0");
            assertThat(row.required("rowNumber").asInt()).isEqualTo(2);
        }
    }

    // Implements: [REQ-02] [AC-19] [AC-24] [AC-31].
    @Test
    void recentTasksOpenCommittedPublicationAndRejectedRowWithTheirCompletionTimes() throws Exception {
        JsonNode first = preview("standard.csv", "3");
        String committedId = first.required("id").asText();
        JsonNode committed = submit(committedId, "3", status().isOk());
        JsonNode rejected = preview("aliases.csv", "5");
        String rejectedId = rejected.required("id").asText();
        submit(rejectedId, "3", status().isUnprocessableEntity());

        ObjectNode expected = contract("recent-batches.json").deepCopy();
        String[] ids = {rejectedId, committedId};
        for (int i = 0; i < ids.length; i++) {
            Batch saved = batchMapper.findBatch(scopeId, Long.parseLong(ids[i])).get();
            ObjectNode item = (ObjectNode) expected.required("items").get(i);
            String completion = saved.completedAt.toInstant(ZoneOffset.UTC).toString();
            item.put("id", ids[i]).put("scopeId", Long.toString(scopeId))
                    .put("createdAt", saved.createdAt.toInstant(ZoneOffset.UTC).toString())
                    .put("processedAt", completion).put("completedAt", completion);
            assertThat(read(batches() + "/" + ids[i], "10102")).isEqualTo(item);
        }
        assertThat(read(batches() + "?page=1&size=20", "10102")).isEqualTo(expected);
        JsonNode result = read(batches() + "/" + committedId + "/rows?page=1&size=20", "10102").at("/items/0");
        assertThat(result.required("action").asText()).isEqualTo("INSERT");
        assertThat(read("/api/scopes/" + scopeId + "/recruitment-publications/" + result.required("publicationId").asText(),
                "10102").at("/fields/headcount").asText()).isEqualTo("3");
        assertThat(read(batches() + "/" + rejectedId + "/rows?page=1&size=20", "10102")
                .at("/items/0/issues/0/code").asText()).isEqualTo("UNCONFIRMED_UPDATE");
        assertThat(submit(committedId, "3", status().isOk())).isEqualTo(committed);
        for (String id : ids) {
            Batch saved = batchMapper.findBatch(scopeId, Long.parseLong(id)).get();
            assertThat(saved.processedAt).as(saved.status).isEqualTo(saved.completedAt);
        }
    }

    // Implements: [AC-25] [AC-31].
    @Test
    void savingFieldConfirmationAdvancesTheBatchProcessingTime() throws Exception {
        submit(preview("standard.csv", "3").required("id").asText(), "3", status().isOk());
        JsonNode preview = preview("aliases.csv", "5");
        String id = preview.required("id").asText();
        ObjectNode request = contract("confirmations.json").required("partialRequest").deepCopy();
        request.put("revision", "3");
        JsonNode saved = body(mvc.perform(put(batches() + "/" + id + "/confirmations").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(request.toString())).andExpect(status().isOk()).andReturn());
        assertThat(saved.required("status").asText()).isEqualTo("READY");
        JsonNode confirmation = read(batches() + "/" + id + "/rows?page=1&size=20", "10101")
                .at("/items/0/changes/0/confirmation/confirmedAt");
        assertThat(saved.required("processedAt")).isEqualTo(confirmation);
        assertThat(saved.required("processedAt")).isNotEqualTo(preview.required("processedAt"));
        assertThat(read(batches() + "/" + id, "10101")).isEqualTo(saved);
    }

    private JsonNode preview(String name, String headcount) throws Exception {
        String csv = "企业名称,岗位名称,来源渠道,取得时间,出处,发布编号,招聘人数\n"
                + "合成企业甲,采购员,合成招聘公告甲,2026-11-26T09:00:00+08:00,合成交付,AC31," + headcount + "\n";
        MockMultipartFile file = new MockMultipartFile("file", name, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        JsonNode created = body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(t -> t.subject("10101"))))
                .andExpect(status().isCreated()).andReturn());
        assertThat(created.required("processedAt")).isEqualTo(created.required("createdAt"));
        long id = Long.parseLong(created.required("id").asText());
        ObjectNode request = json.createObjectNode().put("revision", "1");
        ArrayNode columns = request.putArray("columns");
        for (JsonNode column : read(batches() + "/" + id + "/mapping", "10101").required("columns")) {
            ObjectNode choice = columns.addObject();
            choice.set("sourceIndex", column.required("sourceIndex"));
            choice.set("targetField", column.required("targetField"));
        }
        mvc.perform(put(batches() + "/" + id + "/mapping").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(request.toString())).andExpect(status().isOk());
        Batch mapped = batchMapper.findBatch(scopeId, id).get();
        assertThat(mapped.processedAt).isAfter(mapped.createdAt);
        JsonNode result = body(mvc.perform(multipart(batches() + "/" + id + "/preview").file(file).param("revision", "2")
                .with(jwt().jwt(t -> t.subject("10101")))).andExpect(status().isOk()).andReturn());
        assertThat(batchMapper.findBatch(scopeId, id).get().processedAt).isAfter(mapped.processedAt);
        return result;
    }

    private JsonNode submit(String id, String revision, ResultMatcher expected) throws Exception {
        return body(mvc.perform(post(batches() + "/" + id + "/submit").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("revision", revision).toString()))
                .andExpect(expected).andReturn());
    }

    private JsonNode read(String url, String subject) throws Exception {
        return body(mvc.perform(get(url).with(jwt().jwt(t -> t.subject(subject)))).andExpect(status().isOk()).andReturn());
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
