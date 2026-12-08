package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Publication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PublicationControllerTest extends ImportApiTestSupport {
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 26, 1, 30);
    private static final String PRECISE = "900719925474099312345";
    @Autowired ImportBatchMapper batchesMapper;
    @Autowired PublicationMapper publications;

    // Implements: [REQ-02] [INV-01] [AC-02] [AC-24]
    @Test
    @DisplayName("AC-02/AC-24 详情保留精确人数和未知值，出处与正式字段只显示获准投影")
    void mapsTheSharedPublicationContractForKnownAndUnknownValues() throws Exception {
        restrictDisplay();
        long precise = seed(TIME, 201, "COMMITTED", PRECISE);
        long unknown = seed(TIME, 201, "COMMITTED", null);
        JsonNode contract = contract("publication.json");
        assertDetail(precise, contract.get("detail"));
        assertDetail(unknown, contract.get("unknown"));
    }

    // Implements: [REQ-02] [AC-02] [AC-25]
    @Test
    @DisplayName("AC-02/AC-25 列表先排除未生效及受限发布，再按首次生效时间和 ID 倒序分页")
    void paginatesOnlyVisibleEffectivePublicationsInStableOrder() throws Exception {
        restrictDisplay();
        long older = seed(TIME.minusHours(1), 201, "COMMITTED", null);
        long firstTie = seed(TIME, 201, "COMMITTED", PRECISE);
        long secondTie = seed(TIME, 201, "COMMITTED", null);
        seed(TIME.plusHours(1), 203, "COMMITTED", null);
        seed(TIME.plusHours(2), 201, "READY", null);
        long[] order = {secondTie, firstTie, older};
        for (int i = 0; i < order.length; i++) {
            JsonNode page = body(mvc.perform(get(url(scopeId)).param("page", Integer.toString(i + 1))
                    .param("size", "1").with(jwt())).andExpect(status().isOk()).andReturn());
            assertThat(page.path("total").intValue()).isEqualTo(3);
            assertThat(page.path("items").size()).isEqualTo(1);
            assertThat(page.path("items").get(0).path("id").textValue()).isEqualTo(Long.toString(order[i]));
        }
    }

    // Implements: [REQ-01] [INV-01] [AC-25]
    @Test
    @DisplayName("AC-25 未生效、受限或不存在的发布按 ID 查询统一返回 404")
    void treatsRestrictedAndAbsentPublicationsIndistinguishably() throws Exception {
        restrictDisplay();
        long hidden = seed(TIME, 203, "COMMITTED", PRECISE);
        long pending = seed(TIME, 201, "READY", PRECISE);
        assertThat(notFound(hidden)).isEqualTo(notFound(Long.MAX_VALUE));
        assertThat(notFound(pending)).isEqualTo(notFound(Long.MAX_VALUE));
    }

    // Implements: [REQ-01] [AC-25]
    @Test
    @DisplayName("AC-25 明确请求未授权范围时，列表与详情均返回 403")
    void deniesTheRequestedScopeForListAndDetail() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization)
                .check(any(), eq("102"), eq(QUERY_RESULT));
        for (String suffix : new String[] {"?page=1&size=1", "/42"}) {
            JsonNode body = body(mvc.perform(get(url(102) + suffix).with(jwt()))
                    .andExpect(status().isForbidden()).andReturn());
            assertThat(body.path("code").textValue()).isEqualTo("FORBIDDEN");
            assertThat(body.has("batchId")).isFalse();
        }
    }

    // Implements: [REQ-02] [AC-02]
    @ParameterizedTest(name = "AC-02 非法发布查询分页 {0} 返回 400")
    @ValueSource(strings = {"?page=0&size=1", "?page=1&size=0", "?page=1&size=101", "?page=1&size=x", "?page=1"})
    void rejectsInvalidPagination(String query) throws Exception {
        JsonNode error = body(mvc.perform(get(url(scopeId) + query).with(jwt()))
                .andExpect(status().isBadRequest()).andReturn());
        assertThat(error.path("code").textValue()).isEqualTo("BAD_REQUEST");
    }

    @Test
    @DisplayName("AC-24/25 仅字段可见时分页按字段出处过滤，历史字段取首条已生效证据")
    void pagesUsingCurrentAndLegacyFieldSources() throws Exception {
        jdbc.update("UPDATE scope_source_policy SET display_fields=IF(source_id=201,JSON_ARRAY('salary'),JSON_ARRAY()) "
                + "WHERE scope_id=?", scopeId);
        long legacy = seed(TIME, 201, "COMMITTED", null);
        long updated = seed(TIME.plusHours(1), 201, "COMMITTED", null);
        long second = seed(TIME.plusHours(2), 203, "COMMITTED", null);
        jdbc.update("UPDATE publication_source SET publication_id=? WHERE scope_id=? AND publication_id=?", updated, scopeId, second);
        long evidence = jdbc.queryForObject("SELECT id FROM publication_source WHERE scope_id=? AND publication_id=? AND source_id=203",
                Long.class, scopeId, updated);
        publications.saveFieldSource(scopeId, updated, "salary", evidence);
        JsonNode page = body(mvc.perform(get(url(scopeId)).param("page", "1").param("size", "1").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(page.required("total").intValue()).isEqualTo(1);
        assertThat(page.at("/items/0/id").textValue()).isEqualTo(Long.toString(legacy));
        assertThat(page.at("/items/0/fields/salary").textValue()).isEqualTo("受限薪资");
        assertThat(page.at("/items/0/sources")).isEmpty();
        JsonNode beyond = body(mvc.perform(get(url(scopeId)).param("page", "2").param("size", "1").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(beyond.required("items")).isEmpty();
        assertThat(beyond.required("total").intValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-24 发布列表显式报告无效的来源字段策略")
    void invalidPolicyFailsEvenWhenNoFieldWouldBeVisible() throws Exception {
        seed(TIME, 201, "COMMITTED", null);
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY('invalidField') WHERE scope_id=? AND source_id=201",
                scopeId);
        mvc.perform(get(url(scopeId)).param("page", "1").param("size", "1").with(jwt()))
                .andExpect(status().isInternalServerError());
    }

    @Test
    @Transactional
    @DisplayName("AC-02/25 可见发布按页读取，单页查询次数不随授权范围内发布总数增加")
    void readsOnePageWithBoundedQueries() throws Exception {
        restrictDisplay();
        seed(TIME, 201, "COMMITTED", null);
        int first = queryCountForFirstPage(1);
        for (int i = 0; i < 8; i++) {
            seed(TIME, 201, "COMMITTED", null);
        }
        assertThat(queryCountForFirstPage(9)).isLessThanOrEqualTo(first);
    }

    private int queryCountForFirstPage(int total) throws Exception {
        int before = sessionSelectCount();
        JsonNode page = body(mvc.perform(get(url(scopeId)).param("page", "1").param("size", "1").with(jwt()))
                .andExpect(status().isOk()).andReturn());
        assertThat(page.path("total").intValue()).isEqualTo(total);
        assertThat(page.path("items")).hasSize(1);
        return sessionSelectCount() - before;
    }

    private int sessionSelectCount() {
        return jdbc.queryForObject("SHOW SESSION STATUS LIKE 'Com_select'", (rs, row) -> rs.getInt(2));
    }

    private void assertDetail(long id, JsonNode example) throws Exception {
        JsonNode actual = body(mvc.perform(get(url(scopeId) + "/" + id).with(jwt()))
                .andExpect(status().isOk()).andReturn());
        ObjectNode expected = example.deepCopy();
        expected.put("id", Long.toString(id));
        assertThat(actual).isEqualTo(expected);
    }

    private ObjectNode notFound(long id) throws Exception {
        JsonNode result = body(mvc.perform(get(url(scopeId) + "/" + id).with(jwt()))
                .andExpect(status().isNotFound()).andReturn());
        assertThat(result).isNotNull();
        assertThat(result.isObject()).isTrue();
        ObjectNode error = (ObjectNode) result;
        assertThat(error.path("code").textValue()).isEqualTo("NOT_FOUND");
        assertThat(error.remove("requestId").textValue()).isNotBlank();
        return error;
    }

    private void restrictDisplay() {
        jdbc.update("UPDATE scope_source_policy SET display_fields='[]' WHERE scope_id=? AND source_id=203", scopeId);
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY('companyName','jobTitle','publishedOn',"
                + "'headcount','descriptionExcerpt','skillRequirements','sourceChannel','obtainedAt','provenance') "
                + "WHERE scope_id=? AND source_id=201", scopeId);
    }

    private long seed(LocalDateTime effectiveAt, long sourceId, String status, String headcount) {
        Batch batch = new Batch();
        batch.scopeId = scopeId;
        batch.uploadedBy = 10101;
        batch.fileDigest = new byte[32];
        batch.status = status;
        batch.revision = 1;
        batch.createdAt = TIME.minusMinutes(1);
        batch.completedAt = "COMMITTED".equals(status) ? effectiveAt : null;
        batch.issues = "[]";
        assertThat(batchesMapper.insertBatch(batch)).isEqualTo(1);

        Row row = new Row();
        row.scopeId = scopeId;
        row.batchId = batch.id;
        row.rowNumber = 2;
        row.sourceId = sourceId;
        row.obtainedAt = TIME;
        row.sourcePublicationNumber = "PRIVATE-001";
        row.originalUrl = "https://example.test/restricted";
        row.provenance = "获准出处";
        row.fields = "{}";
        row.issues = "[]";
        assertThat(batchesMapper.insertRow(row)).isEqualTo(1);

        Publication publication = new Publication();
        publication.scopeId = scopeId;
        publication.companyName = "合成企业甲";
        publication.jobTitle = "数据分析助理";
        publication.headcount = headcount;
        publication.publishedOn = headcount == null ? null : LocalDate.of(2026, 11, 25);
        publication.descriptionExcerpt = "统计分析";
        publication.skillRequirements = "统计分析";
        publication.salary = "受限薪资";
        publication.effectiveAt = effectiveAt;
        publication.nameDigest = new byte[32];
        assertThat(publications.insertPublication(publication)).isEqualTo(1);
        assertThat(publications.insertEvidence(scopeId, publication.id, batch.id, row.rowNumber)).isEqualTo(1);
        return publication.id;
    }

    private static String url(long scopeId) {
        return "/api/scopes/" + scopeId + "/recruitment-publications";
    }
}
