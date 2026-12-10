package com.yt.data.security;

import java.util.Arrays;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import com.yt.data.DataApplication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.service.ImportPreviewService;
import com.yt.data.service.ImportSubmitService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.StreamUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = DataApplication.class, properties = "spring.autoconfigure.exclude="
        + "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
        + "org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration")
@Import({AuthorizationClientTest.ProbeController.class, AuthorizationClientTest.TestDataService.class})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("authorization-client-test")
@MockBean({SourcePolicyMapper.class, ImportPreviewService.class, ImportSubmitService.class})
class AuthorizationClientTest {
    private static final String SUBMIT = "/api/scopes/101/import-batches/42/submit";
    private static final String INTERNAL_CHECK = "/internal/authorizations/check";
    private static final String PASSWORD = "synthetic-tls-secret";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Queue<AuthorizationRequest> AUTHORIZATIONS = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger SUBMISSIONS = new AtomicInteger();
    private static volatile String authorizationResponse;

    @TempDir
    static Path directory;

    private static KeyPair signingKey;
    private static KeyPair otherKey;
    private static HttpsServer userService;
    private static ExecutorService executor;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuthorizationClient authorizations;

    @Autowired
    private JwtDecoder decoder;

    @DynamicPropertySource
    static void configureAuthorization(DynamicPropertyRegistry properties) throws Exception {
        KeyPairGenerator keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        signingKey = keys.generateKeyPair();
        otherKey = keys.generateKeyPair();
        Path publicKey = directory.resolve("public.pem");
        Files.write(publicKey, ("-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(signingKey.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n").getBytes(StandardCharsets.US_ASCII));
        properties.add("JWT_PUBLIC_KEY_FILE", publicKey::toString);

        Path serverIdentity = generateIdentity("user-service", "localhost");
        Path clientIdentity = generateIdentity("data-service", "data-service");
        Path serverTrust = createTrustStore("trusted-data-service", clientIdentity);
        Path clientTrust = createTrustStore("trusted-user-service", serverIdentity);
        userService = startAuthorizationServer(serverIdentity, serverTrust);
        properties.add("authorization.client.url", () -> "https://localhost:" + userService.getAddress().getPort());
        properties.add("authorization.client.key-store", clientIdentity::toString);
        properties.add("authorization.client.key-store-password", () -> PASSWORD);
        properties.add("authorization.client.trust-store", clientTrust::toString);
        properties.add("authorization.client.trust-store-password", () -> PASSWORD);
        properties.add("authorization.client.connect-timeout-millis", () -> 1500);
        properties.add("authorization.client.read-timeout-millis", () -> 1000);
    }

    @BeforeEach
    void resetAuthorizationServer() {
        AUTHORIZATIONS.clear();
        SUBMISSIONS.set(0);
        authorizationResponse = "204";
    }

    @AfterAll
    static void stopAuthorizationServer() {
        if (userService != null) {
            userService.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] locally reject invalid JWTs before checking authorization or submitting.
    @ParameterizedTest(name = "AC-25 本服务拒绝 {0} JWT，且未请求授权或继续提交")
    @ValueSource(strings = {"missing", "signature", "issuer", "audience", "expired", "missing-expiry", "missing-audience"})
    void rejectsInvalidBearerBeforeCallingUserService(String reason) throws Exception {
        MockHttpServletRequestBuilder request = post(SUBMIT);
        if (!"missing".equals(reason)) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt(reason));
        }
        mvc.perform(request).andExpect(status().isUnauthorized());
        assertThat(AUTHORIZATIONS).isEmpty();
        assertThat(SUBMISSIONS.get()).isZero();
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] preserve the original bearer and operation in the mutual TLS request.
    @Test
    @DisplayName("AC-25 双向 TLS 携带原 JWT、字符串 scopeId 和 action，204 后才继续提交")
    void sendsOriginalBearerAndScopeUsingMutualTls() throws Exception {
        String token = jwt("valid");
        mvc.perform(post(SUBMIT).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNoContent());

        assertAuthorizationRequest(token, "101", "SUBMIT");
        assertThat(SUBMISSIONS.get()).isOne();
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27] each import step needs a current mTLS authorization.
    @ParameterizedTest(name = "AC-25/27 {0} 携带原 JWT 和范围，撤权后再次核权并拒绝")
    @ValueSource(strings = {"DOWNLOAD_TEMPLATE", "UPLOAD", "READ_MAPPING", "SAVE_MAPPING",
            "PREVIEW", "CONFIRM", "SUBMIT", "QUERY_RESULT"})
    void checksEachActionAgainAfterTheGrantIsWithdrawn(String action) throws Exception {
        assertThat(AuthorizationClient.Action.values()).as("可经双向 TLS 请求的导入授权动作")
                .extracting(AuthorizationClient.Action::name).contains(action);
        AuthorizationClient.Action operation = AuthorizationClient.Action.valueOf(action);
        String token = jwt("valid");
        Jwt subject = decoder.decode(token);
        authorizations.check(subject, "102", operation);
        assertAuthorizationRequest(token, "102", action);

        authorizationResponse = "403";
        assertThatThrownBy(() -> authorizations.check(subject, "102", operation))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejection -> assertThat(rejection.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertAuthorizationRequest(token, "102", action);
    }

    private static void assertAuthorizationRequest(String token, String scope, String action) throws IOException {
        AuthorizationRequest request = onlyAuthorizationRequest();
        assertThat(request.method).isEqualTo("POST");
        assertThat(request.path).isEqualTo(INTERNAL_CHECK);
        assertThat(request.service).isEqualTo("CN=data-service");
        assertThat(request.authorization).isEqualTo("Bearer " + token);
        assertThat(JSON.readTree(request.body)).isEqualTo(JSON.createObjectNode().put("scopeId", scope).put("action", action));
    }

    // Implements: [AC-25] [ARCH-09]. Keep the same request ID for the mTLS call and its public error.
    @Test
    @DisplayName("AC-25 网关请求标识传到权限服务并保留在拒绝回执中")
    void propagatesTheGatewayRequestIdAcrossMutualTlsAndTheErrorResponse() throws Exception {
        String requestId = "1df72761-145e-4bc9-b25b-036ba524ba0d";
        authorizationResponse = "403";
        mvc.perform(post(SUBMIT).header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt("valid"))
                .header("X-Request-Id", requestId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.requestId").value(requestId));
        assertThat(onlyAuthorizationRequest().requestId).isEqualTo(requestId);
        assertThat(SUBMISSIONS.get()).isZero();
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] explicit denies and dependency failures prevent submission.
    @ParameterizedTest(name = "AC-25 授权接口遇到 {0}，数据服务返回 {1} 并阻止提交")
    @CsvSource({"401,401", "403,403", "500,503", "200,503", "timeout,503", "disconnect,503"})
    void preservesDenialsAndFailsClosedOnAuthorizationDependencyFailure(String response, int expectedStatus) throws Exception {
        authorizationResponse = response;
        String token = jwt("valid");
        Instant started = Instant.now();
        mvc.perform(post(SUBMIT).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().is(expectedStatus));

        assertThat(onlyAuthorizationRequest().authorization).isEqualTo("Bearer " + token);
        assertThat(SUBMISSIONS.get()).isZero();
        if ("timeout".equals(response)) {
            assertThat(Duration.between(started, Instant.now())).isLessThan(Duration.ofSeconds(4));
        }
    }

    private static AuthorizationRequest onlyAuthorizationRequest() {
        assertThat(AUTHORIZATIONS).hasSize(1);
        return AUTHORIZATIONS.remove();
    }

    private static String jwt(String reason) throws Exception {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().subject("10101").jwtID("synthetic-token")
                .issuer("issuer".equals(reason) ? "wrong-issuer" : "user-service")
                .issueTime(Date.from(now.minusSeconds(120)));
        if (!"missing-audience".equals(reason)) {
            claims.audience("audience".equals(reason) ? "wrong-audience" : "forcast-system");
        }
        if (!"missing-expiry".equals(reason)) {
            claims.expirationTime(Date.from("expired".equals(reason) ? now.minusSeconds(2) : now.plusSeconds(300)));
        }
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
        token.sign(new RSASSASigner((RSAPrivateKey) ("signature".equals(reason) ? otherKey : signingKey).getPrivate()));
        return token.serialize();
    }

    private static HttpsServer startAuthorizationServer(Path identity, Path trustStore) throws Exception {
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(loadStore(identity), PASSWORD.toCharArray());
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(loadStore(trustStore));
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(keys.getKeyManagers(), trust.getTrustManagers(), null);

        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(tls) {
            @Override
            public void configure(HttpsParameters parameters) {
                SSLParameters ssl = getSSLContext().getDefaultSSLParameters();
                ssl.setNeedClientAuth(true);
                parameters.setSSLParameters(ssl);
            }
        });
        executor = Executors.newCachedThreadPool();
        server.setExecutor(executor);
        server.createContext("/", exchange -> respond((HttpsExchange) exchange));
        server.start();
        return server;
    }

    private static void respond(HttpsExchange exchange) throws IOException {
        try {
            String body = StreamUtils.copyToString(exchange.getRequestBody(), StandardCharsets.UTF_8);
            AUTHORIZATIONS.add(new AuthorizationRequest(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                    exchange.getSSLSession().getPeerPrincipal().getName(), exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION),
                    exchange.getRequestHeaders().getFirst("X-Request-Id"), body));
            String response = authorizationResponse;
            if ("timeout".equals(response)) {
                try {
                    new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            } else if (!"disconnect".equals(response)) {
                exchange.sendResponseHeaders(Integer.parseInt(response), -1);
            }
        } finally {
            exchange.close();
        }
    }

    private static Path generateIdentity(String name, String dnsName) throws Exception {
        Path file = directory.resolve(name + ".p12");
        Path keytool = Paths.get(System.getProperty("java.home"), "bin", "keytool");
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "identity", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=" + name, "-ext", "san=dns:" + dnsName, "-validity", "2",
                "-storetype", "PKCS12", "-keystore", file.toString(), "-storepass", PASSWORD, "-keypass", PASSWORD,
                "-noprompt").redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) {
            String diagnostics = StreamUtils.copyToString(output, StandardCharsets.UTF_8);
            assertThat(process.waitFor()).as(diagnostics).isZero();
        }
        return file;
    }

    private static Path createTrustStore(String name, Path identity) throws Exception {
        Path file = directory.resolve(name + ".p12");
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        trust.setCertificateEntry("trusted-peer", loadStore(identity).getCertificate("identity"));
        try (OutputStream output = Files.newOutputStream(file)) {
            trust.store(output, PASSWORD.toCharArray());
        }
        return file;
    }

    private static KeyStore loadStore(Path path) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(path)) {
            store.load(input, PASSWORD.toCharArray());
        }
        return store;
    }

    private static final class AuthorizationRequest {
        private final String method;
        private final String path;
        private final String service;
        private final String authorization;
        private final String requestId;
        private final String body;

        AuthorizationRequest(String method, String path, String service, String authorization, String requestId, String body) {
            this.method = method;
            this.path = path;
            this.service = service;
            this.authorization = authorization;
            this.requestId = requestId;
            this.body = body;
        }
    }

    @TestComponent
    @RestController
    @Profile("authorization-client-test")
    static class ProbeController {
        private final AuthorizationClient authorizations;

        ProbeController(AuthorizationClient authorizations) {
            this.authorizations = authorizations;
        }

        @PostMapping("/api/scopes/{scopeId}/import-batches/{batchId}/submit")
        ResponseEntity<Void> submit(@PathVariable("scopeId") String scopeId, @AuthenticationPrincipal Jwt jwt) {
            authorizations.check(jwt, scopeId, AuthorizationClient.Action.SUBMIT);
            SUBMISSIONS.incrementAndGet();
            return ResponseEntity.noContent().build();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Profile("authorization-client-test")
    static class TestDataService {
        @Bean
        static BeanFactoryPostProcessor noNacosRegistration() {
            return factory -> {
                BeanDefinitionRegistry beans = (BeanDefinitionRegistry) factory;
                beans.removeBeanDefinition("serviceRegistration");
                beans.removeBeanDefinition("importWriteController");
                beans.removeBeanDefinition("importQueryController");
                beans.removeBeanDefinition("mappingController");
                beans.removeBeanDefinition("mappingService");
                beans.removeBeanDefinition("importBatchVisibility");
                beans.removeBeanDefinition("importQueryService");
                beans.removeBeanDefinition("publicationController");
                beans.removeBeanDefinition("publicationQueryService");
                beans.removeBeanDefinition("industryAnalysisService");
                beans.removeBeanDefinition("industryAnalysisController");
                for (String bean : Arrays.asList("scheduledSourceController","scheduledSources","courseEvidenceController","teachingEvidence","skillCandidates","sourceGovernanceController","sourceGovernance","classificationService","modelAnalysisService","modelAnalysisController","courseWorkflowController","campusReports","campusReportController")) {
                    beans.removeBeanDefinition(bean);
                }
                beans.removeBeanDefinition("reviewPreview");
                beans.removeBeanDefinition("successfulImports");
                beans.removeBeanDefinition("confirmationService");
                beans.removeBeanDefinition("confirmationController");
            };
        }
    }
}
