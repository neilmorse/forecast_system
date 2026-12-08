package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultMatcher;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Implements: [REQ-02] [AC-02] [AC-24] [AC-29]
class AnalysisFieldsTest extends MigratedImportHttpTestSupport {
    private static final String[] TARGETS = {"companyName", "jobTitle", "sourceChannel", "obtainedAt", "provenance",
            "sourcePublicationNumber", "workCity", "industryCategory", "skillRequirements", "publishedOn"};
    @Test
    void ac29AllFourMissingFieldsRemainVisibleAfterCommitAndUnknownDateIsNull() throws Exception {
        String id = preview(",,,");
        JsonNode expected = contract("analysis-row.json");
        assertThat(row(id)).isEqualTo(expected);
        assertThat(storedMissing(id)).isEqualTo(expected.required("missingAnalysisFields"));
        assertThat(submitBatch(id, "3").required("status").asText()).isEqualTo("COMMITTED");
        JsonNode committed = row(id);
        assertThat(committed.required("missingAnalysisFields")).isEqualTo(expected.required("missingAnalysisFields"));
        JsonNode detail = publication(committed.required("publicationId").asText());
        assertThat(detail.at("/fields/publishedOn").isNull()).isTrue();
        assertThat(first(publications() + "?page=1&size=20")).isEqualTo(detail);
    }

    @Test
    void ac02NewAnalysisValuesAgreeInPreviewCommittedRowListAndDetail() throws Exception {
        String id = preview("宁波市,制造业,采购核算,2026-11-25");
        assertValues(row(id), "宁波市", "制造业");
        submitBatch(id, "3");
        JsonNode committed = row(id);
        JsonNode detail = publication(committed.required("publicationId").asText());
        assertValues(committed, "宁波市", "制造业");
        assertValues(detail, "宁波市", "制造业");
        assertThat(first(publications() + "?page=1&size=20")).isEqualTo(detail);
        assertThat(storedMissing(id)).isEqualTo(json.createArrayNode());
    }

    @Test
    void ac02UpdateRequiresConfirmationForEachCityAndIndustryAndPreservesBlankDateAndSkill() throws Exception {
        String original = preview("宁波市,制造业,采购核算,2026-11-25");
        submitBatch(original, "3");
        String publicationId = row(original).required("publicationId").asText();
        String update = preview("杭州市,信息服务业,,");
        JsonNode pending = row(update);
        assertThat(pending.path("changes")).hasSize(2);
        ObjectNode request = json.createObjectNode().put("revision", "3");
        ArrayNode confirmations = request.putArray("confirmations");
        for (JsonNode change : pending.required("changes")) {
            String field = change.required("field").asText();
            assertThat(field).isIn("workCity", "industryCategory");
            boolean city = "workCity".equals(field);
            assertThat(change.path("previousValue").textValue()).isEqualTo(city ? "宁波市" : "制造业");
            assertThat(change.path("proposedValue").textValue()).isEqualTo(city ? "杭州市" : "信息服务业");
            confirmations.addObject().put("rowNumber", 2).put("field", field).put("basis", "已核对本行出处");
        }
        assertValues(publication(publicationId), "宁波市", "制造业");
        JsonNode rejected = submitBatch(update, "3", status().isUnprocessableEntity());
        assertThat(rejected.required("issues").get(0).path("code").asText()).isEqualTo("UNCONFIRMED_UPDATE");
        assertValues(publication(publicationId), "宁波市", "制造业");

        update = preview("杭州市,信息服务业,,");
        mvc.perform(put(batches() + "/" + update + "/confirmations").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(request.toString())).andExpect(status().isOk());
        assertThat(submitBatch(update, "4").required("status").asText()).isEqualTo("COMMITTED");
        assertThat(row(update).path("missingAnalysisFields")).isEqualTo(json.createArrayNode().add("skillRequirements").add("publishedOn"));
        assertValues(publication(publicationId), "杭州市", "信息服务业");
        assertThat(jdbc.queryForList("SELECT f.field_code FROM publication_field_source f JOIN publication_source s "
                + "ON s.scope_id=f.scope_id AND s.id=f.evidence_id WHERE f.scope_id=? AND s.batch_id=? ORDER BY f.field_code",
                String.class, scopeId, update)).containsExactly("industryCategory", "workCity");
    }

    @ParameterizedTest(name = "AC-24/29 收窄 {0} 时隐藏缺项，裁剪的有值字段不能成为缺项")
    @ValueSource(strings = {"retain_fields", "display_fields"})
    void ac24OnlyProvenAndCurrentlyAuthorizedMissingFieldsAreReturned(String permission) throws Exception {
        jdbc.update("UPDATE scope_source_policy SET " + permission + "=JSON_REMOVE(" + permission
                + ",JSON_UNQUOTE(JSON_SEARCH(" + permission + ",'one','industryCategory'))) WHERE scope_id=? AND source_id=201", scopeId);
        String id = preview("华东,制造业,,");
        submitBatch(id, "3");
        ArrayNode known = json.createArrayNode().add("workCity").add("skillRequirements").add("publishedOn");
        assertThat(row(id).path("missingAnalysisFields")).isEqualTo(known);
        assertThat(row(id).path("fields").has("industryCategory")).isFalse();
        JsonNode detail = publication(row(id).required("publicationId").asText());
        assertThat(detail.path("fields").has("industryCategory")).isFalse();
        assertThat(storedMissing(id)).isEqualTo(known);
        String blankIndustry = preview("华东,,,");
        assertThat(storedMissing(blankIndustry)).isEqualTo(known);

        jdbc.update("UPDATE scope_source_policy SET " + permission + "=JSON_REMOVE(" + permission
                + ",JSON_UNQUOTE(JSON_SEARCH(" + permission + ",'one','workCity'))) WHERE scope_id=? AND source_id=201", scopeId);
        ArrayNode stillVisible = json.createArrayNode().add("skillRequirements").add("publishedOn");
        assertThat(row(id).path("missingAnalysisFields")).isEqualTo(stillVisible);
        jdbc.update("UPDATE scope_source_policy SET " + permission + "=JSON_ARRAY_APPEND(" + permission
                + ",'$','industryCategory') WHERE scope_id=? AND source_id=201", scopeId);
        assertThat(row(blankIndustry).path("missingAnalysisFields")).isEqualTo(stillVisible);
    }

    @Test
    void ac29V006CommittedRowRemainsReadableWithoutInferringMissingFields() throws Exception {
        JsonNode historical = first(path(101) + "/11/rows?page=1&size=20");
        assertThat(historical.at("/fields/headcount").asText()).isEqualTo("5");
        assertThat(historical.at("/fields/publishedOn").isNull()).isTrue();
        assertThat(historical.path("missingAnalysisFields")).isEqualTo(json.createArrayNode());
        assertThat(jdbc.queryForObject("SELECT missing_analysis_fields FROM import_row WHERE scope_id=101 AND batch_id=11",
                String.class)).isNull();
        assertThat(read("/api/scopes/101/recruitment-publications/21").at("/fields/publishedOn").isNull()).isTrue();
    }

    private void assertValues(JsonNode view, String city, String industry) {
        assertThat(view.at("/fields/workCity").textValue()).isEqualTo(city);
        assertThat(view.at("/fields/industryCategory").textValue()).isEqualTo(industry);
        assertThat(view.at("/fields/skillRequirements").textValue()).isEqualTo("采购核算");
        assertThat(view.at("/fields/publishedOn").textValue()).isEqualTo("2026-11-25");
    }

    private String preview(String analysis) throws Exception {
        String csv = "企业名称,岗位名称,来源渠道,取得时间,出处,发布编号,工作城市,行业分类,技能要求,原始发布日期\n"
                + "合成企业甲,采购员,合成招聘公告甲,2026-11-26T09:02:00+08:00,合成交付第 2 行,A-01," + analysis + "\n";
        MockMultipartFile file = new MockMultipartFile("file", "standard.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        String id = body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(t -> t.subject("10101"))))
                .andExpect(status().isCreated()).andReturn()).required("id").asText();
        ObjectNode request = json.createObjectNode().put("revision", "1");
        ArrayNode columns = request.putArray("columns");
        for (int i = 0; i < TARGETS.length; i++) {
            columns.addObject().put("sourceIndex", i + 1).put("targetField", TARGETS[i]);
        }
        mvc.perform(put(batches() + "/" + id + "/mapping").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(request.toString())).andExpect(status().isOk());
        mvc.perform(multipart(batches() + "/" + id + "/preview").file(file).param("revision", "2")
                .with(jwt().jwt(t -> t.subject("10101")))).andExpect(status().isOk());
        return id;
    }

    private JsonNode submitBatch(String id, String revision) throws Exception {
        return submitBatch(id, revision, status().isOk());
    }

    private JsonNode submitBatch(String id, String revision, ResultMatcher expected) throws Exception {
        return body(mvc.perform(post(batches() + "/" + id + "/submit").with(jwt().jwt(t -> t.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("revision", revision).toString()))
                .andExpect(expected).andReturn());
    }

    private JsonNode storedMissing(String batch) throws Exception {
        String value = jdbc.queryForObject("SELECT missing_analysis_fields FROM import_row WHERE scope_id=? AND batch_id=?", String.class, scopeId, batch);
        assertThat(value).isNotNull();
        return json.readTree(value);
    }

    private JsonNode read(String path) throws Exception {
        return body(mvc.perform(get(path).with(jwt().jwt(t -> t.subject("10101")))).andExpect(status().isOk()).andReturn());
    }

    private JsonNode first(String path) throws Exception { return read(path).required("items").get(0); }
    private JsonNode row(String batch) throws Exception { return first(batches() + "/" + batch + "/rows?page=1&size=20"); }
    private String publications() { return "/api/scopes/" + scopeId + "/recruitment-publications"; }
    private JsonNode publication(String id) throws Exception { return read(publications() + "/" + id); }
}
