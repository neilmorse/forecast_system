package com.yt.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.http.HttpMethod.POST;

class ModelRetryTest {
    private final ObjectMapper json = new ObjectMapper();
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final ModelRegistry registry=mock(ModelRegistry.class);
    private final ModelJobs jobs = new ModelJobs(db, null, json, registry);
    private ModelRegistry.Target target(String name) {
        ModelRegistry.Target t=new ModelRegistry.Target();t.model=name;t.endpoint="https://tokeasy.ai/v1";t.credential="test";return t;
    }
    private final MockRestServiceServer provider = MockRestServiceServer.bindTo(
            (RestTemplate) ReflectionTestUtils.getField(jobs, "http")).build();

    private void verifyCompletion(String status, String result, String failure, String providerModel, String candidates) throws Exception {
        verifyCompletion(status, result, failure, providerModel, candidates, false);
    }

    private void verifyCompletion(String status, String result, String failure, String providerModel, String candidates,
                                  boolean batchImport) throws Exception {
        String id = UUID.randomUUID().toString();
        ObjectNode input = json.createObjectNode().put("requestId", id).put("publicationId", "5").put("publicationVersion", "1");
        if (batchImport) input.put("purpose", "batchImport");
        input.putObject("fields").put("skillRequirements", "合成输入");
        Map<String,Object> config = new HashMap<>();
        config.put("version", "1");
        config.put("model", batchImport ? "deepseek-v4.1-flash" : "synthetic");
        when(db.queryForList(contains("FROM model_config"), eq(101L))).thenReturn(Collections.singletonList(config));
        Map<String,Object> row = new HashMap<>();
        row.put("fields", input.get("fields").toString());
        when(db.queryForMap(contains("FROM model_task"), eq(101L), eq(2L), eq(id))).thenReturn(row);

        when(registry.target(101L,"1")).thenReturn(target(config.get("model").toString()));
        jobs.run(101, 2, input);
        provider.verify();
        verify(db).update(startsWith("UPDATE model_task SET status="), eq(status), eq(result), eq(failure),
                eq(providerModel), eq(candidates), eq(101L), eq(2L), eq(id));
    }

    @Test @DisplayName("AC-40 批次分析展示语义标签与获准原词，保留原技能列表")
    void batchTagRetainsEvidence() throws Exception {
        JsonNode fields = json.createObjectNode().put("skillRequirements", "熟悉 K8s 编排");
        String result = ReflectionTestUtils.invokeMethod(jobs, "batchSummary",
                "{\"jobFamily\":\"运维\",\"skills\":[\"K8s\"],\"skillTags\":[{\"term\":\"K8s\",\"label\":\"Kubernetes\"}]}", fields);
        assertEquals("Kubernetes", json.readTree(result).at("/skillTags/0/label").asText());
        assertEquals("K8s", json.readTree(result).at("/skills/0").asText());
        assertThrows(IllegalStateException.class, () -> ReflectionTestUtils.invokeMethod(jobs, "batchSummary",
                "{\"jobFamily\":\"运维\",\"skills\":[\"K8s\"],\"skillTags\":[{\"term\":\"云平台\",\"label\":\"Kubernetes\"}]}", fields));
    }

    static Stream<Arguments> batchReplies() {
        return Stream.of(
                Arguments.of("", "stop", "模型回复正文为空"),
                Arguments.of("{}", "stop", "模型回复缺少 jobFamily"),
                Arguments.of("{\"jobFamily\":null}", "stop", "jobFamily 应为文本"),
                Arguments.of("{\"jobFamily\":\"\"}", "stop", "模型回复缺少 skills"),
                Arguments.of("{\"jobFamily\":\"\",\"skills\":\"\"}", "stop", "skills 应为数组"),
                Arguments.of("{\"jobFamily\":\"\",\"skills\":[]}", "stop", "模型回复缺少 skillTags"),
                Arguments.of("{\"jobFamily\":\"\",\"skills\":[],\"skillTags\":[]}", "stop", null));
    }

    @ParameterizedTest(name = "AC-40 匹配结果可回查，第 {index} 种模型回复")
    @MethodSource("batchReplies")
    void recordsBatchDiagnosis(String content, String finish, String reason) throws Exception {
        ObjectNode reply = json.createObjectNode().put("model", "synthetic");
        reply.putArray("choices").addObject().put("finish_reason", finish).putObject("message").put("content", content);
        provider.expect(method(POST)).andRespond(withSuccess(reply.toString(), MediaType.APPLICATION_JSON));
        verifyCompletion(reason == null ? "SUCCEEDED" : "FAILED", reason == null ? content : null,
                reason == null ? null : reason + "（finish_reason=" + finish + "）", "synthetic", null, true);
    }

    private void expectTagReply(int budget, String finish, String content) {
        ObjectNode reply = json.createObjectNode().put("model", "synthetic");
        reply.putArray("choices").addObject().put("finish_reason", finish).putObject("message").put("content", content);
        provider.expect(method(POST)).andExpect(jsonPath("$.max_tokens").value(budget))
                .andExpect(jsonPath("$.thinking.type").value("disabled"))
                .andRespond(withSuccess(reply.toString(), MediaType.APPLICATION_JSON));
    }

    private static final String UNGROUNDED = "{\"jobFamily\":\"\",\"skills\":[\"推测技能\"],\"skillTags\":[{\"term\":\"推测技能\",\"label\":\"推测技能\"}]}";

    @ParameterizedTest(name = "AC-40/AC-11 原词依据校验失败后带纠错提示重试一次，再次不符时保留失败")
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void retriesUngroundedBatchWithFeedback(boolean recover) throws Exception {
        String valid = "{\"jobFamily\":\"\",\"skills\":[\"合成输入\"],\"skillTags\":[{\"term\":\"合成输入\",\"label\":\"标签\"}]}";
        expectTagReply(4096, "stop", UNGROUNDED);
        ObjectNode reply = json.createObjectNode().put("model", "synthetic");
        reply.putArray("choices").addObject().put("finish_reason", "stop").putObject("message").put("content", recover ? valid : UNGROUNDED);
        provider.expect(method(POST)).andExpect(jsonPath("$.messages[0].content",
                        org.hamcrest.Matchers.containsString("上一次回复未通过校验")))
                .andRespond(withSuccess(reply.toString(), MediaType.APPLICATION_JSON));
        verifyCompletion(recover ? "SUCCEEDED" : "FAILED", recover ? valid : null,
                recover ? null : "技能词缺少获准岗位原文依据（finish_reason=stop）", "synthetic", null, true);
    }

    @Test @DisplayName("AC-40/AC-11 批次技能匹配截断后提高上限重试一次，保存完整标签")
    void recoversTruncatedTags() throws Exception {
        String full = "{\"jobFamily\":\"\",\"skills\":[\"合成输入\"],\"skillTags\":[{\"term\":\"合成输入\",\"label\":\"合成标签\"}]}";
        expectTagReply(4096, "length", "{");
        expectTagReply(8192, "stop", full);
        verifyCompletion("SUCCEEDED", full, null, "synthetic", null, true);
    }

    @Test @DisplayName("AC-40/AC-11 批次技能匹配再次截断时保留失败原因")
    void rejectsRepeatedTruncation() throws Exception {
        expectTagReply(4096, "length", "{");
        expectTagReply(8192, "length", "{");
        verifyCompletion("FAILED", null, "模型输出达到长度上限，结果被截断（finish_reason=length）", "synthetic", null, true);
    }

    @Test @DisplayName("AC-40 上传阶段单次匹配技能标签使用完整输出额度")
    void uploadTagsUseFullBudget() throws Exception {
        Map<String,Object> config = new HashMap<>();
        config.put("model", "deepseek-v4.1-flash");
        config.put("version", "6");
        when(db.queryForList(contains("FROM model_config"), eq(101L))).thenReturn(Collections.singletonList(config));
        expectTagReply(8192, "stop", "{\"jobFamily\":\"\",\"skills\":[],\"skillTags\":[]}");
        when(registry.target(101L,"6")).thenReturn(target("deepseek-v4.1-flash"));
        assertEquals("[]", jobs.importTags(101, Collections.singletonList("合成输入")).toString());
        provider.verify();
    }

    @Test @DisplayName("AC-11 临时失败只重试一次，重试成功无技能时保留成功空结果")
    void succeedsOnSecondAttempt() throws Exception {
        provider.expect(method(POST)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        provider.expect(method(POST)).andRespond(withSuccess(
                "{\"model\":\"synthetic\",\"choices\":[{\"message\":{\"content\":\"{\\\"candidates\\\":[]}\"}}]}", MediaType.APPLICATION_JSON));
        verifyCompletion("SUCCEEDED", "抽取完成，无结果", null, "synthetic", "[]");
    }

    @Test @DisplayName("AC-11 两次临时失败后保存错误原因，拒绝响应直接失败")
    void retainsFailureAfterRetry() throws Exception {
        provider.expect(method(POST)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        provider.expect(method(POST)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        verifyCompletion("FAILED", null, "模型服务 HTTP 503", null, null);
    }

    @Test @DisplayName("AC-11 模型明确拒绝时保存原因并结束本次任务")
    void noRetryForDeniedInput() throws Exception {
        provider.expect(method(POST)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        verifyCompletion("FAILED", null, "模型服务 HTTP 403", null, null);
    }
    @Test @DisplayName("AC-42 主模型达到连续失败阈值后本次请求改用备用模型及其凭据")
    void switchesToBackup() {
        ModelRegistry.Target primary=target("primary"), backup=target("backup");
        backup.credential="backup-test";
        when(registry.target(101L,"1")).thenReturn(primary,backup);
        when(registry.record(101L,primary,null,false,true,null)).thenReturn(true);
        provider.expect(jsonPath("$.model").value("primary")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        provider.expect(jsonPath("$.model").value("backup")).andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("Authorization","Bearer backup-test"))
            .andRespond(withSuccess("{\"usage\":{\"total_tokens\":12}}", MediaType.APPLICATION_JSON));
        Map<String,Object> config=Collections.singletonMap("version","1");
        ReflectionTestUtils.invokeMethod(jobs,"completion",101L,config,null,"测试",json.createObjectNode(),false);
        provider.verify();
        verify(registry).record(101L,backup,null,true,false,12L);
    }
}
