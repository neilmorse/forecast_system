package com.yt.gateway.security;

import com.yt.gateway.GatewayApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.server.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.rate-limit.trusted-proxy-host=127.0.0.1",
        "gateway.rate-limit.login.replenish-rate=1", "gateway.rate-limit.login.burst-capacity=60",
        "gateway.rate-limit.login.requested-tokens=60",
        "gateway.rate-limit.protected.replenish-rate=1", "gateway.rate-limit.protected.burst-capacity=120",
        "gateway.rate-limit.protected.requested-tokens=60", "spring.redis.timeout=500ms"
})
@Import(GatewayRateLimitTest.TestDiscovery.class)
@ActiveProfiles("gateway-rate-limit-test")
@EnabledIfEnvironmentVariable(named = "RATE_LIMIT_TEST_REDIS_PORT", matches = "[0-9]+")
class GatewayRateLimitTest {
    private static final String REQUEST_ID = "X-Request-Id";
    private static final String SESSION = "/api/session";
    private static final String BATCHES = "/api/scopes/101/import-batches";
    private static final String PUBLICATIONS = "/api/scopes/102/recruitment-publications";
    private static final AtomicInteger FORWARDED = new AtomicInteger();
    private static DisposableServer downstream;

    @LocalServerPort int port;
    @Autowired RedisConnectionFactory redis;
    @MockBean ReactiveJwtDecoder decoder;

    @DynamicPropertySource
    static void configureTestDependencies(DynamicPropertyRegistry properties) {
        properties.add("spring.redis.host", () -> "127.0.0.1");
        properties.add("spring.redis.port", () -> System.getenv("RATE_LIMIT_TEST_REDIS_PORT"));
        properties.add("spring.redis.password", () -> System.getenv("RATE_LIMIT_TEST_REDIS_PASSWORD"));
        downstream = HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> request.receive()
                .then(Mono.defer(() -> {
                    FORWARDED.incrementAndGet();
                    return response.status(200).header("Content-Type", "application/json")
                            .sendString(Mono.just("{\"ok\":true}")).then();
                }))).bindNow();
    }

    @BeforeEach
    void preparesTheVerifiedUsers() {
        FORWARDED.set(0);
        allowToken("first-token", "50101");
        allowToken("renewed-token", "50101");
        allowToken("other-user", "50102");
        allowToken("dependency-outage", "50103");
        when(decoder.decode("invalid")).thenReturn(Mono.error(new BadJwtException("synthetic invalid JWT")));
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) {
            downstream.disposeNow();
        }
    }

    // Verifies: [REQ-01] [AC-25].
    @Test
    @DisplayName("AC-25 可信代理提供的不同连接来源分别使用登录令牌桶")
    void limitsLoginByTheConnectionSourceSuppliedByTheTrustedProxy() {
        WebTestClient trustedProxy = client("127.0.0.1");
        login(trustedProxy, "192.0.2.10").exchange().expectStatus().isOk();
        assertError(login(trustedProxy, "192.0.2.10"), 429, "TOO_MANY_REQUESTS");
        login(trustedProxy, "192.0.2.11").exchange().expectStatus().isOk();
        assertThat(FORWARDED.get()).isEqualTo(2);
    }

    // Verifies: [REQ-01] [AC-25] [INV-01].
    @Test
    @DisplayName("AC-25 未受信连接按实际对端限流，转发头不改变来源")
    void usesTheSocketPeerWhenTheForwarderIsNotTrusted() {
        WebTestClient direct = client("127.0.0.2");
        login(direct, "192.0.2.20").exchange().expectStatus().isOk();
        assertError(login(direct, "192.0.2.21"), 429, "TOO_MANY_REQUESTS");
        login(client("127.0.0.3"), "192.0.2.21").exchange().expectStatus().isOk();
        assertThat(FORWARDED.get()).isEqualTo(2);
    }

    // Verifies: [REQ-01] [AC-25] [INV-01].
    @Test
    @DisplayName("AC-25 可信代理缺失或提供无效来源时按实际对端限流")
    void usesTheSocketPeerForInvalidSourceValues() {
        WebTestClient trustedProxy = client("127.0.0.1");
        login(trustedProxy, null).exchange().expectStatus().isOk();
        assertError(login(trustedProxy, "192.0.2.30, 192.0.2.31"), 429, "TOO_MANY_REQUESTS");
        assertError(login(trustedProxy, "unknown"), 429, "TOO_MANY_REQUESTS");
        assertThat(FORWARDED.get()).isEqualTo(1);
    }

    // Verifies: [REQ-01] [AC-25].
    @Test
    @DisplayName("AC-25 受保护路由按已验证用户跨路由和令牌共享限额")
    void sharesTheProtectedBucketAcrossRoutesAndTokensOfTheSameUser() {
        WebTestClient first = client("127.0.0.1");
        WebTestClient second = client("127.0.0.2");
        protectedRequest(first, SESSION, "invalid").exchange().expectStatus().isUnauthorized();
        protectedRequest(first, SESSION, "first-token").exchange().expectStatus().isOk();
        protectedRequest(second, BATCHES, "renewed-token").exchange().expectStatus().isOk();
        assertError(protectedRequest(second, PUBLICATIONS, "renewed-token"), 429, "TOO_MANY_REQUESTS");
        protectedRequest(second, PUBLICATIONS, "other-user").exchange().expectStatus().isOk();
        assertThat(FORWARDED.get()).isEqualTo(3);
    }

    // Verifies: [REQ-01] [AC-25].
    @Test
    @DisplayName("AC-25 Redis 超时使登录及受保护请求返回 503，恢复后可转发")
    void failsClosedDuringAnActualRedisTimeout() {
        WebTestClient client = client("127.0.0.1");
        login(client, "192.0.2.40").exchange().expectStatus().isOk();
        try (RedisConnection control = redis.getConnection()) {
            control.execute("CLIENT", bytes("PAUSE"), bytes("2500"), bytes("ALL"));
        }
        try {
            assertError(login(client, "192.0.2.41"), 503, "SERVICE_UNAVAILABLE");
            assertError(protectedRequest(client, BATCHES, "dependency-outage"), 503, "SERVICE_UNAVAILABLE");
            assertThat(FORWARDED.get()).isEqualTo(1);
        } finally {
            awaitRedis();
        }
        protectedRequest(client, BATCHES, "dependency-outage").exchange().expectStatus().isOk();
        assertThat(FORWARDED.get()).isEqualTo(2);
    }

    private void awaitRedis() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (true) {
            try (RedisConnection connection = redis.getConnection()) {
                assertThat(connection.ping()).isEqualTo("PONG");
                return;
            } catch (QueryTimeoutException paused) {
                if (System.nanoTime() >= deadline) {
                    throw new AssertionError("专用 Redis 在暂停窗口结束后仍不可用", paused);
                }
            }
        }
    }

    private static WebTestClient.RequestHeadersSpec<?> login(WebTestClient gateway, String forwarded) {
        return gateway.post().uri(SESSION).headers(headers -> {
            if (forwarded != null) {
                headers.add("X-Forwarded-For", forwarded);
            }
        }).contentType(MediaType.APPLICATION_JSON).bodyValue("{\"username\":\"synthetic\",\"password\":\"synthetic\"}");
    }

    private static WebTestClient.RequestHeadersSpec<?> protectedRequest(WebTestClient gateway, String path, String token) {
        return gateway.get().uri(path).headers(headers -> {
            headers.setBearerAuth(token);
            headers.add("X-Forwarded-For", "192.0.2.100");
            headers.add("X-User-Id", "50102");
        });
    }

    private static void assertError(WebTestClient.RequestHeadersSpec<?> request, int status, String code) {
        request.header(REQUEST_ID, "untrusted-request-id").exchange().expectStatus().isEqualTo(status)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody().consumeWith(response -> {
                    String requestId = response.getResponseHeaders().getFirst(REQUEST_ID);
                    assertThat(requestId).matches("[0-9a-f-]{36}");
                    String body = new String(response.getResponseBody(), StandardCharsets.UTF_8);
                    assertThat(body).contains("\"code\":\"" + code + "\"", "\"requestId\":\"" + requestId + "\"")
                            .doesNotContain("untrusted-request-id");
                });
    }

    private void allowToken(String token, String subject) {
        when(decoder.decode(token)).thenReturn(Mono.just(Jwt.withTokenValue(token)
                .header("alg", "RS256").subject(subject).build()));
    }

    private WebTestClient client(String localAddress) {
        HttpClient connection = HttpClient.create().bindAddress(() -> new InetSocketAddress(localAddress, 0));
        return WebTestClient.bindToServer(new ReactorClientHttpConnector(connection))
                .baseUrl("http://127.0.0.1:" + port).build();
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Profile("gateway-rate-limit-test")
    static class TestDiscovery {
        @Bean
        static BeanFactoryPostProcessor replaceNacosDiscovery() {
            return factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("serviceDiscovery");
        }

        @Bean
        DiscoveryClient syntheticDiscovery() {
            return new DiscoveryClient() {
                @Override
                public String description() {
                    return "Synthetic downstream for rate limit validation";
                }

                @Override
                public List<ServiceInstance> getInstances(String serviceId) {
                    return Collections.singletonList(new DefaultServiceInstance(serviceId, serviceId, "127.0.0.1",
                            downstream.port(), false));
                }

                @Override
                public List<String> getServices() {
                    return Arrays.asList("user-service", "data-service");
                }
            };
        }
    }
}
