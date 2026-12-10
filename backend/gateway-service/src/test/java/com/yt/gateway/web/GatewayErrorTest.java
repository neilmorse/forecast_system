package com.yt.gateway.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.gateway.GatewayApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.cloud.gateway.httpclient.response-timeout=1s")
@Import(GatewayErrorTest.TestDiscovery.class)
@ActiveProfiles("gateway-error-test")
class GatewayErrorTest {
    private static final String ID = "X-Request-Id";
    private static final String TOKEN = "synthetic-valid";
    private static final String BATCHES = "/api/scopes/101/import-batches";
    private static final String SUBMIT = BATCHES + "/42/submit";
    private static final String SECRET = "synthetic internal data";
    private static final String ERROR_JSON = "{\"code\":\"UNPROCESSABLE_ENTITY\",\"message\":\"导入批次不可提交\","
            + "\"requestId\":\"old\",\"batchId\":\"42\",\"internal\":\"" + SECRET + "\","
            + "\"issues\":[{\"code\":\"INVALID_FIELD\",\"rowNumber\":8,\"field\":\"companyName\","
            + "\"message\":\"企业名称必填\",\"rawValue\":\"" + SECRET + "\"}]}";
    private static final String MAPPING_CONFLICT = "{\"code\":\"DUPLICATE_TARGET_MAPPING\",\"message\":\"目标字段重复\","
            + "\"batchId\":\"42\",\"issues\":["
            + "{\"code\":\"DUPLICATE_TARGET_MAPPING\",\"sourceIndex\":1,\"field\":\"region\",\"message\":\"第 1 列冲突\"},"
            + "{\"code\":\"DUPLICATE_TARGET_MAPPING\",\"sourceIndex\":3,\"field\":\"region\",\"message\":\"第 3 列冲突\"}]}";
    private static final Queue<String> FORWARDED_IDS = new ConcurrentLinkedQueue<>();
    private static DisposableServer downstream;

    @Autowired WebTestClient gateway;
    @Autowired ObjectMapper json;
    @MockBean ReactiveJwtDecoder decoder;
    @MockBean ReactiveStringRedisTemplate redis;

    @DynamicPropertySource
    static void startSyntheticDownstream(DynamicPropertyRegistry properties) {
        downstream = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) ->
                request.receive().aggregate().asString().defaultIfEmpty("").flatMap(body -> {
                    String trace = request.requestHeaders().get(ID);
                    FORWARDED_IDS.add(trace == null ? "" : trace);
                    String uri = request.uri();
                    response.header(ID, "untrusted-downstream-id");
                    if (uri.equals(BATCHES + "/42/mapping")) {
                        return response.status(422).header(HttpHeaders.CONTENT_TYPE, "application/json")
                                .sendString(Mono.just(MAPPING_CONFLICT)).then();
                    }
                    if (uri.endsWith("=invalid")) {
                        return response.status(422).header(HttpHeaders.CONTENT_TYPE, "application/json")
                                .sendString(Mono.just(ERROR_JSON)).then();
                    }
                    if (uri.endsWith("=unauthorized") || uri.endsWith("=forbidden")) {
                        return response.status(uri.endsWith("=unauthorized") ? 401 : 403)
                                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                                .header(HttpHeaders.CONTENT_TYPE, "application/json")
                                .sendString(Mono.just(ERROR_JSON)).then();
                    }
                    if (uri.endsWith("=slow-analysis")) {
                        return Mono.delay(Duration.ofSeconds(31)).then(response.status(200).send().then());
                    }
                    if (uri.endsWith("=timeout")) {
                        return Mono.delay(Duration.ofSeconds(3)).then(response.status(200).send().then());
                    }
                    if (uri.endsWith("=disconnect")) {
                        response.withConnection(connection -> connection.dispose());
                        return Mono.empty();
                    }
                    if (uri.endsWith("=unavailable")) {
                        return response.status(503).sendString(Mono.just(SECRET)).then();
                    }
                    return response.status(200).header(HttpHeaders.CONTENT_TYPE, "application/json")
                            .sendString(Mono.just("{\"ok\":true}")).then();
                })).bindNow();
    }

    @BeforeEach
    void acceptsOnlyTheSyntheticTestTokenAndResetsCapturedRequests() {
        FORWARDED_IDS.clear();
        when(decoder.decode(TOKEN)).thenReturn(Mono.just(Jwt.withTokenValue(TOKEN).header("alg", "RS256")
                .subject("10101").build()));
        when(redis.<List<Long>>execute(any(), anyList(), anyList()))
                .thenReturn(Flux.just(Arrays.asList(1L, 1L)));
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) {
            downstream.disposeNow();
        }
    }

    // Implements: [REQ-02] [AC-18] [AC-25]
    @Test
    @DisplayName("AC-18/AC-25 下游 422 保留获准批次和可定位行问题，并使用网关请求标识")
    void preservesTheControlled422ContractWithTheGeneratedRequestId() throws Exception {
        EntityExchangeResult<byte[]> result = send("invalid").expectStatus().isEqualTo(422)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON).expectBody().returnResult();
        JsonNode value = error(result, "UNPROCESSABLE_ENTITY");
        assertThat(value.path("batchId").textValue()).isEqualTo("42");
        assertThat(value.path("message").textValue()).isEqualTo("导入批次不可提交");
        assertThat(value.path("issues")).isEqualTo(json.readTree("[{\"code\":\"INVALID_FIELD\","
                + "\"rowNumber\":8,\"field\":\"companyName\",\"message\":\"企业名称必填\"}]"));
        assertThat(value.toString()).doesNotContain(SECRET, "old");
        assertForwarded(result);
    }

    // Implements: [REQ-02] [AC-27]
    @Test
    @DisplayName("AC-27 保存映射的 422 回执保留每个冲突源列的位置、目标字段和本次请求标识")
    void preservesConflictingSourcePositionsWhenSavingMapping() throws Exception {
        EntityExchangeResult<byte[]> result = gateway.put().uri(BATCHES + "/42/mapping")
                .headers(headers -> headers.setBearerAuth(TOKEN)).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"revision\":\"1\",\"columns\":[{\"sourceIndex\":1,\"targetField\":\"region\"},"
                        + "{\"sourceIndex\":3,\"targetField\":\"region\"}]}").exchange()
                .expectStatus().isEqualTo(422).expectBody().returnResult();
        JsonNode value = error(result, "DUPLICATE_TARGET_MAPPING");
        assertThat(value.path("batchId").asText()).isEqualTo("42");
        assertThat(value.path("message").asText()).isEqualTo("目标字段重复");
        assertThat(value.path("issues")).isEqualTo(json.readTree(MAPPING_CONFLICT).get("issues"));
        assertForwarded(result);
    }

    // Implements: [REQ-01] [AC-25]
    @Test
    @DisplayName("AC-25 无令牌的网关 401 使用统一错误体，且没有下游调用")
    void normalizesA401BeforeRouting() throws Exception {
        EntityExchangeResult<byte[]> result = gateway.get().uri(BATCHES).header(ID, "client-supplied")
                .exchange().expectStatus().isUnauthorized().expectHeader().exists(HttpHeaders.WWW_AUTHENTICATE)
                .expectBody().returnResult();
        assertNoResource(error(result, "UNAUTHORIZED"));
        assertThat(FORWARDED_IDS).isEmpty();
    }

    // Implements: [REQ-01] [AC-25]
    @ParameterizedTest(name = "AC-25 下游 {1} 维持状态，受限批次和行问题不得回传")
    @CsvSource({"unauthorized,401,UNAUTHORIZED", "forbidden,403,FORBIDDEN"})
    void preservesDeniedStatusesWithoutResourceDetails(String call, int status, String code) throws Exception {
        EntityExchangeResult<byte[]> result = send(call).expectStatus().isEqualTo(status).expectBody().returnResult();
        assertNoResource(error(result, code));
        if (status == 401) {
            assertThat(result.getResponseHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE)).isEqualTo("Bearer");
        }
        assertForwarded(result);
    }

    // Implements: [REQ-02] [INV-07] [AC-25]
    @ParameterizedTest(name = "AC-25 下游 {0} 返回 503 且提交不重放")
    @ValueSource(strings = {"timeout", "disconnect", "unavailable"})
    void mapsTransportAndDependencyFailuresTo503WithoutRetry(String call) throws Exception {
        EntityExchangeResult<byte[]> result = send(call).expectStatus().isEqualTo(HttpStatus.SERVICE_UNAVAILABLE)
                .expectBody().returnResult();
        assertNoResource(error(result, "SERVICE_UNAVAILABLE"));
        assertForwarded(result);
    }

    // Implements: [AC-18] [AC-25]
    @Test
    @DisplayName("AC-18/AC-25 意外网关故障返回 500、请求标识及受控消息")
    void mapsAnUnexpectedGatewayFailureTo500() throws Exception {
        EntityExchangeResult<byte[]> result = send("unexpected").expectStatus().is5xxServerError()
                .expectBody().returnResult();
        assertThat(result.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertNoResource(error(result, "INTERNAL_SERVER_ERROR"));
        assertThat(FORWARDED_IDS).isEmpty();
    }

    // Implements: [REQ-02] [AC-25]
    @Test
    @DisplayName("AC-25 成功响应保留原内容，每请求生成独立且可追踪的标识")
    void leavesSuccessfulContentAloneAndReplacesUntrustedRequestIds() {
        EntityExchangeResult<byte[]> first = send("success").expectStatus().isOk().expectBody().returnResult();
        EntityExchangeResult<byte[]> second = send("success").expectStatus().isOk().expectBody().returnResult();
        assertThat(new String(first.getResponseBody(), StandardCharsets.UTF_8)).isEqualTo("{\"ok\":true}");
        assertThat(new String(second.getResponseBody(), StandardCharsets.UTF_8)).isEqualTo("{\"ok\":true}");
        assertThat(FORWARDED_IDS).containsExactly(requestId(first), requestId(second));
        assertThat(requestId(first)).isNotEqualTo(requestId(second));
    }

    @Test @DisplayName("AC-40 入库后发起分析，超过 30 秒的任务仍能返回结果")
    void allowsSlowBatchAnalysis() {
        gateway.mutate().responseTimeout(Duration.ofSeconds(45)).build().post()
                .uri("/api/scopes/101/analysis-tasks?scenario=slow-analysis")
                .headers(headers -> headers.setBearerAuth(TOKEN)).contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}").exchange().expectStatus().isOk();
        assertThat(FORWARDED_IDS).hasSize(1);
    }

    private WebTestClient.ResponseSpec send(String scenario) {
        return gateway.post().uri(SUBMIT + "?scenario=" + scenario)
                .headers(headers -> headers.setBearerAuth(TOKEN)).header(ID, "client-supplied")
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"revision\":\"1\"}").exchange();
    }

    private JsonNode error(EntityExchangeResult<byte[]> result, String code) throws Exception {
        String id = requestId(result);
        assertThat(result.getResponseBody()).isNotEmpty();
        JsonNode payload = json.readTree(result.getResponseBody());
        assertThat(payload.path("requestId").textValue()).isEqualTo(id);
        assertThat(payload.path("code").textValue()).isEqualTo(code);
        assertThat(payload.path("message").textValue()).isNotBlank();
        return payload;
    }

    private static void assertNoResource(JsonNode payload) {
        assertThat(payload.has("batchId")).isFalse();
        assertThat(payload.path("issues").isArray()).isTrue();
        assertThat(payload.path("issues").isEmpty()).isTrue();
        assertThat(payload.toString()).doesNotContain(SECRET);
    }

    private static void assertForwarded(EntityExchangeResult<byte[]> result) {
        assertThat(FORWARDED_IDS).containsExactly(requestId(result));
    }

    private static String requestId(EntityExchangeResult<byte[]> result) {
        List<String> values = result.getResponseHeaders().get(ID);
        assertThat(values).hasSize(1);
        String id = values.get(0);
        assertThat(id).matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        return id;
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Profile("gateway-error-test")
    static class TestDiscovery {
        @Bean
        static BeanFactoryPostProcessor replaceNacosDiscovery() {
            return factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("serviceDiscovery");
        }

        @Bean
        DiscoveryClient errorTestDiscovery() {
            return new DiscoveryClient() {
                @Override
                public String description() {
                    return "Synthetic error responses";
                }

                @Override
                public List<ServiceInstance> getInstances(String serviceId) {
                    if (!"data-service".equals(serviceId)) {
                        return Collections.emptyList();
                    }
                    return Collections.singletonList(new DefaultServiceInstance(
                            serviceId, serviceId, "127.0.0.1", downstream.port(), false));
                }

                @Override
                public List<String> getServices() {
                    return Collections.singletonList("data-service");
                }
            };
        }

        @Bean
        GlobalFilter unexpectedTestFailure() {
            return (exchange, chain) -> "unexpected".equals(exchange.getRequest().getQueryParams().getFirst("scenario"))
                    ? Mono.error(new IllegalStateException(SECRET)) : chain.filter(exchange);
        }
    }
}
