package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

import static com.yt.data.security.AuthorizationClient.Action.SAVE_MAPPING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Implements: [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-28]
class SaveMappingTest extends ImportApiTestSupport {
    private static final String BASIS = "合成授权交付表第 7 列的字段说明：每次招聘发布分配独立且不复用的编号";
    private final Jwt creator = actor("10101");

    @Test
    @DisplayName("AC-24/27/28 首次保存确认整组，允许多列跳过，获准的岗位编码说明只在本列留存")
    void firstSaveConfirmsChoicesAndExplicitSkips() throws Exception {
        String id = upload(fixture("identity-basis.csv"));
        Timestamp before = processedAt(id);
        ObjectNode request = selections(7);
        column(request, 1).put("targetField", "companyName");
        column(request, 2).put("targetField", "jobTitle");
        column(request, 3).put("targetField", "sourceChannel");
        column(request, 7).put("targetField", "sourcePublicationNumber").put("identityBasis", BASIS);
        JsonNode saved = body(save(creator, scopeId, id, request).andExpect(status().isOk()).andReturn());
        assertThat(saved.required("revision").textValue()).isEqualTo("2");
        assertThat(saved.required("batchId").textValue()).isEqualTo(id);
        assertThat(saved.required("columns").size()).isEqualTo(7);
        for (int i = 0; i < 7; i++) {
            JsonNode col = saved.required("columns").get(i);
            assertThat(col.required("sourceIndex").intValue()).isEqualTo(i + 1);
            assertThat(col.required("confirmed").booleanValue()).isTrue();
            assertThat(col.required("targetField")).isEqualTo(column(request, i + 1).required("targetField"));
            assertThat(col.has("identityBasis")).isFalse();
        }
        assertThat(saved.at("/columns/0/matchMethod").textValue()).isEqualTo("SAME_NAME");
        assertThat(saved.at("/columns/1/matchMethod").textValue()).isEqualTo("MANUAL");
        assertThat(saved.at("/columns/4/matchMethod").textValue()).isEqualTo("UNMATCHED");
        assertThat(jdbc.queryForList("SELECT identity_basis FROM import_column_mapping WHERE scope_id=? AND batch_id=? "
                + "ORDER BY source_index", String.class, scopeId, id)).containsExactly(null, null, null, null, null, null, BASIS);
        assertThat(state(id)).isEqualTo("PENDING_VALIDATION");
        assertThat(processedAt(id)).isAfter(before);
        assertThat(body(mvc.perform(get(batches() + "/" + id + "/mapping").with(jwt().jwt(creator)))
                .andExpect(status().isOk()).andReturn())).isEqualTo(saved);
        verify(authorization).check(creator, Long.toString(scopeId), SAVE_MAPPING);
    }

    @Test
    @DisplayName("AC-27 重复目标逐列报错，保留已有预览的提交资格，保留每个目标的一列后可重新保存")
    void duplicatesPreserveReadyPreviewUntilCorrected() throws Exception {
        String id = Long.toString(historicalPreview(fixture("valid.csv")));
        String uploaded = upload(fixture("valid.csv"));
        int count = jdbc.update("INSERT INTO import_column_mapping (scope_id,batch_id,source_index,source_name,"
                + "target_field,match_method,confirmed,samples) SELECT scope_id,?,source_index,source_name,"
                + "target_field,match_method,1,samples FROM import_column_mapping WHERE scope_id=? AND batch_id=?",
                id, scopeId, uploaded);
        assertThat(state(id)).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_row WHERE scope_id=? AND batch_id=?",
                Integer.class, scopeId, id)).isPositive();
        ObjectNode request = selections(count);
        column(request, 1).put("targetField", "region");
        column(request, 2).put("targetField", "workCity");
        column(request, 3).put("targetField", "region");
        column(request, 4).put("targetField", "workCity");
        ObjectNode error = rejected(creator, scopeId, id, request, 422);
        ObjectNode expected = contract("duplicate-target.json").deepCopy();
        assertThat(error.required("requestId").textValue()).isNotBlank();
        expected.put("batchId", id).set("requestId", error.required("requestId"));
        assertThat(error).isEqualTo(expected);

        column(request, 3).putNull("targetField");
        column(request, 4).putNull("targetField");
        JsonNode saved = body(save(creator, scopeId, id, request).andExpect(status().isOk()).andReturn());
        assertThat(saved.required("revision").textValue()).isEqualTo("2");
        assertThat(state(id)).isEqualTo("PENDING_VALIDATION");
        for (JsonNode col : saved.required("columns")) {
            assertThat(col.required("sampleValues").size()).isZero();
        }
    }

    @ParameterizedTest(name = "AC-25/27 {0} 拒绝保存并保留整批快照")
    @ValueSource(strings = {"旧修订号", "操作撤权", "同范围其他账号", "跨范围批次"})
    void rechecksRevisionAndAuthorization(String scenario) throws Exception {
        String id = upload(fixture("identity-basis.csv"));
        ObjectNode request = selections(7);
        if ("旧修订号".equals(scenario)) {
            jdbc.update("UPDATE import_batch SET revision=2,status='PENDING_VALIDATION' WHERE scope_id=? AND id=?", scopeId, id);
            assertThat(rejected(creator, scopeId, id, request, 409).required("code").textValue())
                    .isEqualTo("BATCH_REVISION_CONFLICT");
        } else if ("操作撤权".equals(scenario)) {
            doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization)
                    .check(creator, Long.toString(scopeId), SAVE_MAPPING);
            assertThat(rejected(creator, scopeId, id, request, 403).has("batchId")).isFalse();
        } else {
            long scope = "跨范围批次".equals(scenario) ? 102 : scopeId;
            assertThat(rejected(actor("10102"), scope, id, request, 404).has("batchId")).isFalse();
        }
    }

    @ParameterizedTest(name = "REQ-02/AC-24/27 识别依据不匹配（{0}）时保留原映射、修订和处理时间")
    @ValueSource(strings = {"摘要", "位置", "字段说明", "缺少说明", "目标"})
    void identityBasisMustMatchApprovedFileAndColumn(String mismatch) throws Exception {
        MockMultipartFile file = fixture("identity-basis.csv");
        if ("摘要".equals(mismatch)) {
            String csv = new String(file.getBytes(), StandardCharsets.UTF_8).replace("00007", "00008");
            file = new MockMultipartFile("file", file.getOriginalFilename(), "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        }
        String id = upload(file);
        ObjectNode request = selections(7);
        ObjectNode selected = column(request, "位置".equals(mismatch) ? 6 : 7);
        selected.put("targetField", "目标".equals(mismatch) ? "jobTitle" : "sourcePublicationNumber");
        if (!"缺少说明".equals(mismatch)) {
            selected.put("identityBasis", "字段说明".equals(mismatch) ? "private@example.test" : BASIS);
        }
        assertThat(rejected(creator, scopeId, id, request, 422).toString()).doesNotContain("private@example.test", BASIS);
    }

    @Test
    @DisplayName("REQ-02/AC-24/27 未获准展示的异名列按位置选择目标，保留空表头和空示例")
    void mapsARedactedAliasByPosition() throws Exception {
        String id = upload(new MockMultipartFile("file", "aliases.csv", "text/csv",
                "合成发布流水号\n00009\n".getBytes(StandardCharsets.UTF_8)));
        ObjectNode request = selections(1);
        column(request, 1).put("targetField", "sourcePublicationNumber");
        JsonNode saved = body(save(creator, scopeId, id, request).andExpect(status().isOk()).andReturn());
        JsonNode col = saved.required("columns").get(0);
        assertThat(col.required("sourceName").isNull()).isTrue();
        assertThat(col.required("sampleValues").size()).isZero();
        assertThat(col.required("targetField").textValue()).isEqualTo("sourcePublicationNumber");
    }

    @ParameterizedTest(name = "AC-27 保存整批选择时拒绝{0}")
    @ValueSource(strings = {"缺列", "重复位置", "未知目标", "缺少目标成员"})
    void rejectsInvalidSelections(String invalid) throws Exception {
        String id = upload(fixture("identity-basis.csv"));
        ObjectNode request = selections(7);
        int status = 422;
        switch (invalid) {
            case "缺列": ((ArrayNode) request.required("columns")).remove(6); break;
            case "重复位置": column(request, 7).put("sourceIndex", 6); break;
            case "未知目标": column(request, 7).put("targetField", "unknown"); break;
            default: column(request, 7).remove("targetField"); status = 400;
        }
        rejected(creator, scopeId, id, request, status);
    }

    private ObjectNode rejected(Jwt actor, long scope, String id, ObjectNode request, int statusCode) throws Exception {
        Map<String, List<Map<String, Object>>> before = snapshot();
        ObjectNode response = (ObjectNode) body(save(actor, scope, id, request).andExpect(status().is(statusCode)).andReturn());
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
        return response;
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        Map<String, List<Map<String, Object>>> result = ImportDatabaseSnapshot.capture(jdbc, scopeId);
        result.put("import_column_mapping", jdbc.queryForList("SELECT * FROM import_column_mapping WHERE scope_id=? "
                + "ORDER BY batch_id,source_index", scopeId));
        return result;
    }

    private String state(String id) {
        return jdbc.queryForObject("SELECT status FROM import_batch WHERE scope_id=? AND id=?", String.class, scopeId, id);
    }

    private Timestamp processedAt(String id) {
        return jdbc.queryForObject("SELECT processed_at FROM import_batch WHERE scope_id=? AND id=?", Timestamp.class, scopeId, id);
    }

    private static Jwt actor(String id) {
        return Jwt.withTokenValue("save-" + id).header("alg", "RS256").subject(id).build();
    }

    private ObjectNode selections(int count) {
        ObjectNode request = json.createObjectNode().put("revision", "1");
        ArrayNode columns = request.putArray("columns");
        for (int i = 1; i <= count; i++) {
            columns.addObject().put("sourceIndex", i).putNull("targetField");
        }
        return request;
    }

    private static ObjectNode column(ObjectNode request, int index) {
        return (ObjectNode) request.required("columns").get(index - 1);
    }

    private String upload(MockMultipartFile file) throws Exception {
        return body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(creator)))
                .andExpect(status().isCreated()).andReturn()).required("id").textValue();
    }

    private ResultActions save(Jwt actor, long scope, String id, ObjectNode request) throws Exception {
        return mvc.perform(put(path(scope) + "/" + id + "/mapping").with(jwt().jwt(actor))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request)));
    }
}
