package com.yt.gateway.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.yt.gateway.GatewayApplication;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "import.upload.max-request-size=128B")
@Import(PublicRoutesTest.TestDiscovery.class)
@ActiveProfiles("public-routes-test")
class PublicRoutesTest {
    private static final String SESSION = "/api/session";
    private static final String BATCHES = "/api/scopes/101/import-batches";
    private static final String SUBMIT = BATCHES + "/42/submit";
    private static final String USER = "user-service";
    private static final String DATA = "data-service";
    private static final String AUDIENCE = "forcast-system";
    private static final Queue<Forwarded> FORWARDED = new ConcurrentLinkedQueue<>();

    private static final String TEMPLATE = "/api/scopes/101/import-template";
    private static final String MAPPING = BATCHES + "/42/mapping";
    private static final String PREVIEW = BATCHES + "/42/preview";

    // Implements: [REQ-02] [AC-25] [AC-27], plan §3 method, path and body of each import step.
    private enum ImportRoute {
        DOWNLOAD_TEMPLATE(HttpMethod.GET, TEMPLATE + "?format=csv", null, ""),
        READ_MAPPING(HttpMethod.GET, MAPPING, null, ""),
        READ_HEADERS(HttpMethod.POST, MAPPING, MediaType.MULTIPART_FORM_DATA, "original"),
        MATCH_TAGS(HttpMethod.POST, BATCHES + "/42/skill-tags", MediaType.MULTIPART_FORM_DATA, "original"),
        SAVE_MAPPING(HttpMethod.PUT, MAPPING, MediaType.APPLICATION_JSON,
                "{\"revision\":\"1\",\"columns\":[{\"sourceIndex\":1,\"targetField\":\"region\"}]}"),
        GENERATE_PREVIEW(HttpMethod.POST, PREVIEW, MediaType.parseMediaType("multipart/form-data;boundary=b"),
                "--b\r\nContent-Disposition:form-data;name=file;filename=a.csv\r\n\r\na\r\n"
                        + "--b\r\nContent-Disposition:form-data;name=revision\r\n\r\n1\r\n--b--\r\n");

        final HttpMethod method;
        final String uri;
        final MediaType contentType;
        final String body;

        ImportRoute(HttpMethod method, String uri, MediaType contentType, String body) {
            this.method = method;
            this.uri = uri;
            this.contentType = contentType;
            this.body = body;
        }
    }

    @TempDir
    static Path directory;

    private static KeyPair signingKey;
    private static KeyPair otherKey;
    private static DisposableServer userService;
    private static DisposableServer dataService;

    @Autowired
    private WebTestClient gateway;
    @MockBean
    private ReactiveStringRedisTemplate redis;

    @DynamicPropertySource
    static void configureGateway(DynamicPropertyRegistry properties) throws Exception {
        KeyPairGenerator keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        signingKey = keys.generateKeyPair();
        otherKey = keys.generateKeyPair();
        Path publicKey = directory.resolve("public.pem");
        Files.write(publicKey, ("-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(signingKey.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n").getBytes(StandardCharsets.US_ASCII));
        properties.add("JWT_PUBLIC_KEY_FILE", publicKey::toString);
        userService = downstream(USER);
        dataService = downstream(DATA);
    }

    @BeforeEach
    void clearForwardedRequests() {
        FORWARDED.clear();
        when(redis.<List<Long>>execute(any(), anyList(), anyList()))
                .thenReturn(Flux.just(Arrays.asList(1L, 1L)));
    }

    @AfterAll
    static void closeDownstreamServers() {
        if (userService != null) {
            userService.disposeNow();
        }
        if (dataService != null) {
            dataService.disposeNow();
        }
    }

    // Implements: [REQ-01] [AC-25], plan §3 the login route is public and keeps its path and body.
    @Test
    @DisplayName("AC-25 登录无需 Bearer，并将原路径和请求体发往用户服务")
    void forwardsPublicLoginToUserService() {
        String body = "{\"username\":\"synthetic-analyst-a\",\"password\":\"synthetic\"}";
        gateway.post().uri(SESSION).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Test-Service", USER);

        Forwarded request = onlyForwarded();
        assertThat(request.method).isEqualTo("POST");
        assertThat(request.uri).isEqualTo(SESSION);
        assertThat(request.body).isEqualTo(body);
        assertThat(request.headers.get(HttpHeaders.AUTHORIZATION)).isNull();
    }

    // Implements: [REQ-01] [AC-25], plan §3 forward only the explicitly listed method/path pairs.
    @ParameterizedTest(name = "AC-25 合法 {0} {1} 仅转发至 {2}")
    @CsvSource({
            "GET,/api/session,user-service", "DELETE,/api/session,user-service",
            "POST,/api/scopes/101/import-batches,data-service", "GET,/api/scopes/101/import-batches?page=1&size=20,data-service",
            "GET,/api/scopes/101/import-batches/42,data-service", "GET,/api/scopes/101/import-batches/42/rows,data-service",
            "PUT,/api/scopes/101/import-batches/42/confirmations,data-service", "POST,/api/scopes/101/import-batches/42/submit,data-service",
            "GET,/api/scopes/101/recruitment-publications,data-service", "GET,/api/scopes/101/recruitment-publications/42,data-service"
    })
    void forwardsAllowedRoutesPreservingPathAndJwt(String method, String uri, String service) throws Exception {
        String token = jwt("valid");
        gateway.method(HttpMethod.valueOf(method)).uri(uri).headers(headers -> headers.setBearerAuth(token)).exchange()
                .expectStatus().isOk().expectHeader().valueEquals("X-Test-Service", service);

        Forwarded request = onlyForwarded();
        assertThat(request.uri).isEqualTo(uri);
        assertThat(request.method).isEqualTo(method);
        assertThat(request.headers.get(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + token);
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27]
    @ParameterizedTest(name = "AC-25/27 {0} 原样转发到数据服务一次")
    @EnumSource(ImportRoute.class)
    void forwardsImportStepToDataService(ImportRoute route) throws Exception {
        String token = jwt("valid");
        EntityExchangeResult<byte[]> result = importRequest(route, route.uri, token).exchange().expectBody().returnResult();
        assertThat(result.getRawStatusCode()).as("%s %s，下游收到 %d 次", route.method, route.uri, FORWARDED.size())
                .isEqualTo(200);
        assertThat(result.getResponseHeaders().getFirst("X-Test-Service")).isEqualTo(DATA);
        Forwarded request = onlyForwarded();
        assertThat(request.method).isEqualTo(route.method.name());
        assertThat(request.uri).isEqualTo(route.uri);
        assertThat(request.headers.get(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + token);
        assertThat(request.headers.get("X-Request-Id")).isNotBlank()
                .isEqualTo(result.getResponseHeaders().getFirst("X-Request-Id"));
        assertThat(request.body).isEqualTo(route.body);
        if (route.contentType != null) {
            assertThat(MediaType.parseMediaType(request.headers.get(HttpHeaders.CONTENT_TYPE))).isEqualTo(route.contentType);
        }
    }

    // Implements: [REQ-01] [AC-25]
    @ParameterizedTest(name = "AC-25 {0} 拒绝 {1} JWT 且不转发")
    @MethodSource("importRoutesWithInvalidJwt")
    void rejectsInvalidJwtForEachImportStep(ImportRoute route, String reason) throws Exception {
        String token = "missing".equals(reason) ? null : jwt(reason);
        importRequest(route, route.uri, token).exchange().expectStatus().isUnauthorized();
        assertThat(FORWARDED).isEmpty();
    }

    static Stream<Arguments> importRoutesWithInvalidJwt() {
        return Arrays.stream(ImportRoute.values()).flatMap(route -> Stream.of("missing", "signature", "issuer", "audience", "expired")
                .map(reason -> Arguments.of(route, reason)));
    }

    // Implements: [REQ-02] [AC-25] [AC-27] [INV-07]
    @ParameterizedTest(name = "AC-25/27 {0} 遇到下游 {1} 时只转发一次")
    @CsvSource({"SAVE_MAPPING,unavailable", "SAVE_MAPPING,disconnect", "GENERATE_PREVIEW,unavailable", "GENERATE_PREVIEW,disconnect"})
    void neverReplaysMappingOrPreview(ImportRoute route, String failure) throws Exception {
        String uri = route.uri + "?failure=" + failure;
        EntityExchangeResult<byte[]> result = importRequest(route, uri, jwt("valid")).exchange().expectBody().returnResult();
        assertThat(result.getStatus().is5xxServerError()).as("%s %s 实际状态 %d，下游收到 %d 次",
                route.method, uri, result.getRawStatusCode(), FORWARDED.size()).isTrue();
        if ("unavailable".equals(failure)) {
            assertThat(result.getRawStatusCode()).isEqualTo(503);
        }
        Forwarded request = onlyForwarded();
        assertThat(request.uri).isEqualTo(uri);
        assertThat(request.method).isEqualTo(route.method.name());
        assertThat(request.body).isEqualTo(route.body);
    }

    private WebTestClient.RequestHeadersSpec<?> importRequest(ImportRoute route, String uri, String token) {
        WebTestClient.RequestBodySpec request = gateway.method(route.method).uri(uri);
        if (token != null) {
            request.headers(headers -> headers.setBearerAuth(token));
        }
        return route.contentType == null ? request
                : request.contentType(route.contentType).bodyValue(route.body.getBytes(StandardCharsets.UTF_8));
    }

    // Verifies: [AC-24] [INV-01].
    @Test
    @DisplayName("AC-24 上传声明长度超限时网关拒绝转发")
    void rejectsKnownOversizeBeforeRouting() throws Exception {
        String token = jwt("valid");
        gateway.post().uri(BATCHES).headers(headers -> headers.setBearerAuth(token))
                .contentLength(129).bodyValue(new byte[129]).exchange()
                .expectStatus().isEqualTo(413).expectBody().jsonPath("$.code").isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(FORWARDED).isEmpty();
    }

    // Verifies: [AC-24] [INV-01].
    @Test
    @DisplayName("AC-24 无声明长度的上传按转发字节计量，超限时中止")
    void rejectsOversizeWhileStreaming() throws Exception {
        String token = jwt("valid");
        byte[] chunk = new byte[66];
        gateway.post().uri(BATCHES).headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(Flux.just(chunk, chunk), byte[].class).exchange()
                .expectStatus().isEqualTo(413).expectBody().jsonPath("$.code").isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(FORWARDED).isEmpty();
    }

    // Implements: [REQ-01] [AC-25], plan §4 reject JWTs that fail signature or claim validation.
    @ParameterizedTest(name = "AC-25 {0} JWT 返回 401 且未转发")
    @ValueSource(strings = {"missing", "signature", "issuer", "audience", "expired", "missing-expiry", "missing-audience"})
    void rejectsInvalidJwtBeforeRouting(String reason) throws Exception {
        WebTestClient.RequestHeadersSpec<?> request = gateway.get().uri(BATCHES);
        if (!"missing".equals(reason)) {
            String token = jwt(reason);
            request.headers(headers -> headers.setBearerAuth(token));
        }
        request.exchange().expectStatus().isUnauthorized();
        assertThat(FORWARDED).isEmpty();
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27], plan §3 internal routes and unlisted methods have no upstream mapping.
    @ParameterizedTest(name = "AC-25 非白名单 {0} {1} 不会到达任一下游")
    @CsvSource({"POST,/internal/authorizations/check", "POST,/api/internal/authorizations/check",
            "POST," + TEMPLATE, "GET," + BATCHES + "/42/skill-tags", "DELETE," + MAPPING, "GET," + PREVIEW, "PUT," + PREVIEW,
            "PUT,/api/session", "DELETE,/api/scopes/101/import-batches/42", "GET,/api/scopes/101/import-batches/42/submit",
            "GET,/api/scopes/other/import-batches", "GET,/api/scopes/101/recruitment-publications/42/rows"})
    void doesNotRouteInternalOrUnlistedRequests(String method, String uri) throws Exception {
        String token = jwt("valid");
        gateway.method(HttpMethod.valueOf(method)).uri(uri).headers(headers -> headers.setBearerAuth(token))
                .exchange().expectStatus().isNotFound();
        assertThat(FORWARDED).isEmpty();
    }

    // Implements: [REQ-01] [AC-25], plan §4 discard client-supplied user, role and scope headers.
    @Test
    @DisplayName("AC-25 客户端身份转发头清除，原 Bearer 保留")
    void stripsClientIdentityHeaders() throws Exception {
        String token = jwt("valid");
        String[] identityHeaders = {"X-User-Id", "x-user-roles", "X-User-Scopes", "X-Scope-Id", "X-Forwarded-User"};
        gateway.get().uri(BATCHES).headers(headers -> {
            headers.setBearerAuth(token);
            for (String header : identityHeaders) {
                headers.set(header, "synthetic-client-supplied-identity");
            }
        }).exchange().expectStatus().isOk();

        Forwarded request = onlyForwarded();
        for (String header : identityHeaders) {
            assertThat(request.headers.get(header)).as(header).isNull();
        }
        assertThat(request.headers.get(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + token);
    }

    // Implements: [AC-25] [INV-07], plan §2 never replay a write after an upstream failure.
    @ParameterizedTest(name = "AC-25 提交遇到 {0} 时只发送一次")
    @ValueSource(strings = {"unavailable", "disconnect"})
    void neverReplaysFailedWrite(String failure) throws Exception {
        String token = jwt("valid");
        String body = "{\"revision\":\"1\"}";
        gateway.post().uri(SUBMIT + "?failure=" + failure).headers(headers -> headers.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange().expectStatus().is5xxServerError();

        Forwarded request = onlyForwarded();
        assertThat(request.method).isEqualTo("POST");
        assertThat(request.body).isEqualTo(body);
    }

    private static Forwarded onlyForwarded() {
        assertThat(FORWARDED).hasSize(1);
        return FORWARDED.remove();
    }

    private static String jwt(String reason) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().subject("10101").jwtID("synthetic-token")
                .issuer("issuer".equals(reason) ? "wrong-issuer" : USER)
                .issueTime(Date.from(now.minusSeconds(120)));
        if (!"missing-audience".equals(reason)) {
            claims.audience("audience".equals(reason) ? "wrong-audience" : AUDIENCE);
        }
        if (!"missing-expiry".equals(reason)) {
            claims.expirationTime(Date.from("expired".equals(reason) ? now.minusSeconds(2) : now.plusSeconds(300)));
        }
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
        token.sign(new RSASSASigner((RSAPrivateKey) ("signature".equals(reason) ? otherKey : signingKey).getPrivate()));
        return token.serialize();
    }

    private static DisposableServer downstream(String service) {
        return HttpServer.create().host("127.0.0.1").port(0).handle((request, response) -> request.receive().aggregate()
                .asString().defaultIfEmpty("").flatMap(body -> {
                    FORWARDED.add(new Forwarded(request.method().name(), request.uri(), body, request.requestHeaders().copy()));
                    if (request.uri().endsWith("?failure=disconnect")) {
                        response.withConnection(connection -> connection.dispose());
                        return Mono.empty();
                    }
                    int status = request.uri().endsWith("?failure=unavailable") ? 503 : 200;
                    return response.status(status).header("X-Test-Service", service).send().then();
                })).bindNow();
    }

    private static final class Forwarded {
        private final String method;
        private final String uri;
        private final String body;
        private final io.netty.handler.codec.http.HttpHeaders headers;

        private Forwarded(String method, String uri, String body, io.netty.handler.codec.http.HttpHeaders headers) {
            this.method = method;
            this.uri = uri;
            this.body = body;
            this.headers = headers;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Profile("public-routes-test")
    static class TestDiscovery {
        @Bean
        static BeanFactoryPostProcessor replaceNacosDiscovery() {
            return factory -> ((BeanDefinitionRegistry) factory).removeBeanDefinition("serviceDiscovery");
        }

        @Bean
        DiscoveryClient testDiscovery() {
            return new DiscoveryClient() {
                @Override
                public String description() {
                    return "Synthetic user and data services";
                }

                @Override
                public List<ServiceInstance> getInstances(String serviceId) {
                    if (!getServices().contains(serviceId)) {
                        return Collections.emptyList();
                    }
                    int port = USER.equals(serviceId) ? userService.port() : dataService.port();
                    return Collections.singletonList(new DefaultServiceInstance(serviceId, serviceId, "127.0.0.1", port, false));
                }

                @Override
                public List<String> getServices() {
                    return Arrays.asList(USER, DATA);
                }
            };
        }
    }
}
