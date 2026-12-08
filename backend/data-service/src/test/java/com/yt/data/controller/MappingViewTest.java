package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.yt.data.security.AuthorizationClient.Action.READ_MAPPING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MappingViewTest extends ImportApiTestSupport {
    private final Jwt creator = actor("10101");
    private final Jwt colleague = actor("10102");
    private static final String CSV = "来源渠道,岗位描述,薪资,地点,地点,私有表头\n"
            + "合成岗位证据来源,\"技能：统计分析\n联系：private@example.test\",受限薪资,甲,乙,私有数据";

    // Implements: [AC-24] [AC-25] [AC-27]
    @Test
    @DisplayName("AC-24/25/27 创建人查看本批有序列映射，只展示获准名称和脱敏示例")
    void creatorReadsOnlyApprovedColumnsAndSamples() throws Exception {
        String id = upload(CSV);
        ObjectNode expected = contract("mapping.json").deepCopy();
        expected.put("batchId", id);
        assertThat(view(creator, id)).isEqualTo(expected);
        verify(authorization).check(creator, Long.toString(scopeId), READ_MAPPING);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_row WHERE scope_id=?", Integer.class, scopeId)).isZero();

        // A stored name alone is insufficient to authorize disclosure on a later read.
        jdbc.update("UPDATE import_column_mapping SET source_name='未获准名称' WHERE scope_id=? AND source_index=2", scopeId);
        ((ObjectNode) expected.required("columns").get(1)).putNull("sourceName");
        assertThat(view(creator, id)).isEqualTo(expected);
    }

    // Implements: [AC-24] [AC-27]
    @Test
    @DisplayName("AC-24/27 来源未判明的单元格不留存，读取映射始终返回空示例")
    void unknownSourceHasNoStoredOrDisplayedSample() throws Exception {
        String id = upload("授权来源,企业名称\n合成招聘公告甲,私有企业");
        List<String> stored = jdbc.queryForList("SELECT samples FROM import_column_mapping WHERE scope_id=? AND batch_id=?",
                String.class, scopeId, id);
        assertThat(stored).containsExactly("[]", "[]");
        JsonNode columns = view(creator, id).required("columns");
        assertThat(columns.size()).isEqualTo(2);
        for (JsonNode column : columns) {
            assertThat(column.required("sampleValues")).isEqualTo(json.createArrayNode());
        }
    }

    // Implements: [AC-24] [AC-25] [AC-27]
    @ParameterizedTest(name = "AC-24/25 来源的 {0} 变更后，再次读取按当前字段用途裁剪")
    @ValueSource(strings = {"display_fields", "retain_fields"})
    void rechecksFieldUseOnEveryRead(String policyField) throws Exception {
        String id = upload(CSV);
        assertThat(view(creator, id).at("/columns/1/sampleValues/0").textValue()).isEqualTo("统计分析");
        jdbc.update("UPDATE scope_source_policy SET " + policyField + "=JSON_ARRAY('sourceChannel') "
                + "WHERE scope_id=? AND source_id=203", scopeId);
        JsonNode filtered = view(creator, id);
        assertThat(filtered.at("/columns/1/sampleValues")).isEqualTo(json.createArrayNode());
        assertThat(filtered.at("/columns/0/sampleValues/0").textValue()).isEqualTo("合成岗位证据来源");
        // Source 201 still permits these fields in this scope.
        jdbc.update("DELETE FROM scope_source_policy WHERE scope_id=? AND source_id=203", scopeId);
        assertThat(view(creator, id).at("/columns/0/sampleValues")).isEqualTo(json.createArrayNode());
    }

    // Implements: [AC-25] [AC-27]
    @ParameterizedTest(name = "AC-25 {0} 中同范围其他账号无法区分本批和不存在的批次")
    @ValueSource(strings = {"MAPPING_REQUIRED", "PENDING_VALIDATION"})
    void onlyCreatorCanReadBeforeAVisibleResult(String state) throws Exception {
        String id = upload(CSV);
        jdbc.update("UPDATE import_batch SET status=?, revision=2 WHERE scope_id=? AND id=?", state, scopeId, id);
        jdbc.update("UPDATE import_column_mapping SET confirmed=1, match_method='MANUAL', target_field='workCity' "
                + "WHERE scope_id=? AND batch_id=? AND source_index=5", scopeId, id);
        JsonNode own = view(creator, id);
        assertThat(own.required("revision").textValue()).isEqualTo("2");
        JsonNode selected = own.required("columns").get(4);
        assertThat(selected.required("matchMethod").textValue()).isEqualTo("MANUAL");
        assertThat(selected.required("targetField").textValue()).isEqualTo("workCity");
        assertThat(selected.required("confirmed").booleanValue()).isTrue();
        assertThat(error(read(colleague, scopeId, id), HttpStatus.NOT_FOUND))
                .isEqualTo(error(read(colleague, scopeId, Long.toString(Long.MAX_VALUE)), HttpStatus.NOT_FOUND));
    }

    // Implements: [AC-25]
    @ParameterizedTest(name = "AC-25 创建人首次读取获准，授权复核返回 {0} 时隐藏批次")
    @EnumSource(value = HttpStatus.class, names = {"FORBIDDEN", "UNAUTHORIZED", "SERVICE_UNAVAILABLE"})
    void deniesRevokedCreatorOrUnavailableAuthorization(HttpStatus denied) throws Exception {
        String id = upload(CSV);
        view(creator, id);
        doThrow(new ResponseStatusException(denied)).when(authorization).check(creator, Long.toString(scopeId), READ_MAPPING);
        assertThat(error(read(creator, scopeId, id), denied))
                .isEqualTo(error(read(creator, scopeId, Long.toString(Long.MAX_VALUE)), denied));
        verify(authorization, times(3)).check(creator, Long.toString(scopeId), READ_MAPPING);
    }

    // Implements: [AC-25]
    @Test
    @DisplayName("AC-25 对显式范围无权返回 403，在获准范围中使用另一范围的批次 ID 返回 404")
    void checksRequestedScopeBeforeResourceVisibility() throws Exception {
        String id = upload(CSV);
        error(read(creator, 102, id), HttpStatus.NOT_FOUND);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization).check(creator, "102", READ_MAPPING);
        error(read(creator, 102, id), HttpStatus.FORBIDDEN);
    }

    // Implements: [AC-24] [AC-25]
    @Test
    @DisplayName("AC-25 已生成预览按可见行开放，创建人不能读取受限结果，失效的旧行不能为其他账号授权")
    void usesCurrentResultVisibilityAfterPreview() throws Exception {
        String id = Long.toString(historicalPreview(fixture("valid.csv")));
        assertThat(view(colleague, id).required("batchId").textValue()).isEqualTo(id);
        jdbc.update("UPDATE scope_source_policy SET display_fields='[]' WHERE scope_id=?", scopeId);
        error(read(creator, scopeId, id), HttpStatus.NOT_FOUND);

        jdbc.update("UPDATE scope_source_policy SET display_fields=retain_fields WHERE scope_id=?", scopeId);
        jdbc.update("UPDATE import_batch SET status='PENDING_VALIDATION' WHERE scope_id=? AND id=?", scopeId, id);
        error(read(colleague, scopeId, id), HttpStatus.NOT_FOUND);
        assertThat(view(creator, id).required("columns")).isEqualTo(json.createArrayNode());
    }

    private String upload(String csv) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "standard.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
        return body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(creator)))
                .andExpect(status().isCreated()).andReturn()).required("id").textValue();
    }

    private static Jwt actor(String id) {
        return Jwt.withTokenValue("mapping-" + id).header("alg", "RS256").subject(id).build();
    }

    private ResultActions read(Jwt actor, long scope, String id) throws Exception {
        return mvc.perform(get(path(scope) + "/" + id + "/mapping").with(jwt().jwt(actor)));
    }

    private JsonNode view(Jwt actor, String id) throws Exception {
        return body(read(actor, scopeId, id).andExpect(status().isOk()).andReturn());
    }

    private ObjectNode error(ResultActions result, HttpStatus expected) throws Exception {
        ObjectNode response = (ObjectNode) body(result.andExpect(status().is(expected.value()))
                .andExpect(jsonPath("$.code").value(expected.name())).andReturn());
        assertThat(response.remove("requestId").textValue()).isNotBlank();
        assertThat(response).isEqualTo(json.createObjectNode().put("code", expected.name())
                .put("message", expected.getReasonPhrase()).set("issues", json.createArrayNode()));
        return response;
    }
}
