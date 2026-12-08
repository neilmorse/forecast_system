package com.yt.user.controller;

import com.yt.user.mapper.UserAccessMapper;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.security.TokenService;
import org.apache.catalina.connector.Connector;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.web.embedded.tomcat.TomcatWebServer;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.StreamUtils;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = InternalAuthorizationTlsTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InternalAuthorizationTlsTest {
    @MockBean private com.yt.user.service.AccessManagementService accessManagement;
    private static final String PASSWORD = "synthetic-tls-password";
    private static final String PATH = "/internal/authorizations/check";

    @TempDir
    static Path directory;

    @Autowired
    private ServletWebServerApplicationContext application;

    @Autowired
    private TokenService tokens;

    @MockBean
    private UserAccessMapper mapper;

    @DynamicPropertySource
    static void configureTls(DynamicPropertyRegistry properties) throws Exception {
        generateIdentity("user-service", "localhost");
        generateIdentity("data-service", "data-service");
        generateIdentity("gateway-service", "gateway-service");
        generateIdentity("untrusted-data-service", "data-service");
        KeyStore clients = trustStore("data-service", "gateway-service");
        Path trustStore = directory.resolve("clients.p12");
        try (OutputStream output = Files.newOutputStream(trustStore)) {
            clients.store(output, PASSWORD.toCharArray());
        }
        properties.add("authorization.tls.port", () -> 0);
        properties.add("authorization.tls.key-store", () -> identityFile("user-service").toString());
        properties.add("authorization.tls.key-store-password", () -> PASSWORD);
        properties.add("authorization.tls.trust-store", trustStore::toString);
        properties.add("authorization.tls.trust-store-password", () -> PASSWORD);

        Path signingKey = directory.resolve("session-signing-key.pem");
        try (InputStream input = new ClassPathResource("fixtures/session-test-key.pkcs8").getInputStream()) {
            String key = Base64.getEncoder().encodeToString(StreamUtils.copyToByteArray(input));
            Files.write(signingKey, ("-----BEGIN PRIVATE KEY-----\n" + key + "\n-----END PRIVATE KEY-----\n")
                    .getBytes(StandardCharsets.US_ASCII));
        }
        properties.add("JWT_PRIVATE_KEY_FILE", signingKey::toString);
    }

    // Implements: [REQ-01] [AC-25], plan §4 authenticate the data service on a real TLS connection.
    @Test
    @DisplayName("AC-25 可信 data-service 证书通过真实双向 TLS 后可查询当前授权")
    void acceptsDataServiceCertificateOverMutualTls() throws Exception {
        String token = tokens.issue(10101L).getAccessToken();
        AuthorizationScope scope = new AuthorizationScope();
        SystemMetaObject.forObject(scope).setValue("id", 101L);
        UserAccess access = new UserAccess();
        MetaObject fields = SystemMetaObject.forObject(access);
        fields.setValue("status", "ACTIVE");
        fields.setValue("roles", Collections.singletonList("DATA_ANALYST"));
        fields.setValue("scopes", Collections.singletonList(scope));
        when(mapper.findUserAccessByToken(eq(10101L), aryEq(tokens.verify(token).getTokenId())))
                .thenReturn(Optional.of(access));

        assertThat(check(tlsConnection("data-service"), token)).isEqualTo(204);
    }

    // Implements: [REQ-01] [AC-25], plan §4 the connector requires a trusted client certificate.
    @ParameterizedTest(name = "AC-25 客户端证书为 {0} 时握手失败")
    @ValueSource(strings = {"none", "untrusted-data-service"})
    void rejectsMissingOrUntrustedClientCertificateDuringHandshake(String identity) throws Exception {
        try (SSLSocket socket = (SSLSocket) clientTls(identity).getSocketFactory().createSocket()) {
            socket.connect(new InetSocketAddress("localhost", tlsPort()), 5000);
            socket.setSoTimeout(5000);
            assertThatThrownBy(socket::startHandshake).isInstanceOfAny(SSLException.class, SocketException.class);
        }
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25], plan §3–4 a trusted certificate must identify data-service.
    @Test
    @DisplayName("AC-25 信任库中的其他服务通过握手后仍被拒绝")
    void rejectsOtherTrustedServiceBeforeCheckingBearer() throws Exception {
        assertThat(check(tlsConnection("gateway-service"), tokens.issue(10101L).getAccessToken())).isEqualTo(403);
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25], plan §4 the HTTP connector does not admit internal requests.
    @Test
    @DisplayName("AC-25 普通 HTTP 入口拒绝内部授权请求和转发身份头")
    void rejectsInternalAuthorizationOnHttpConnector() throws Exception {
        URL url = new URL("http", "localhost", application.getWebServer().getPort(), PATH);
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setRequestProperty("X-Client-Cert", "data-service");
        connection.setRequestProperty("X-Service-Name", "data-service");
        assertThat(check(connection, tokens.issue(10101L).getAccessToken())).isEqualTo(403);
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25], plan §4 authorization errors cannot produce a successful admission.
    @Test
    @DisplayName("AC-25 读取当前授权发生非预期异常时显式返回 500")
    void exposesUnexpectedGrantLookupFailure() throws Exception {
        String token = tokens.issue(10101L).getAccessToken();
        when(mapper.findUserAccessByToken(eq(10101L), aryEq(tokens.verify(token).getTokenId())))
                .thenThrow(new IllegalStateException("synthetic grant lookup failure"));
        assertThat(check(tlsConnection("data-service"), token)).isEqualTo(500);
    }

    private HttpsURLConnection tlsConnection(String identity) throws Exception {
        URL url = new URL("https", "localhost", tlsPort(), PATH);
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setSSLSocketFactory(clientTls(identity).getSocketFactory());
        return connection;
    }

    private int tlsPort() {
        TomcatWebServer server = (TomcatWebServer) application.getWebServer();
        return Arrays.stream(server.getTomcat().getService().findConnectors())
                .filter(Connector::getSecure).mapToInt(Connector::getLocalPort).findFirst()
                .orElseThrow(() -> new AssertionError("Missing mutual TLS connector"));
    }

    private static SSLContext clientTls(String identity) throws Exception {
        KeyManager[] keyManagers = null;
        if (!"none".equals(identity)) {
            KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(identityStore(identity), PASSWORD.toCharArray());
            keyManagers = keys.getKeyManagers();
        }
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(trustStore("user-service"));
        SSLContext tls = SSLContext.getInstance("TLSv1.2");
        tls.init(keyManagers, trust.getTrustManagers(), null);
        return tls;
    }

    private static int check(HttpURLConnection connection, String token) throws Exception {
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Content-Type", "application/json");
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setDoOutput(true);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write("{\"scopeId\":\"101\",\"action\":\"SUBMIT\"}".getBytes(StandardCharsets.UTF_8));
            }
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }

    private static void generateIdentity(String identity, String dnsName) throws Exception {
        Path keytool = Paths.get(System.getProperty("java.home"), "bin", "keytool");
        Process process = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", identity,
                "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=" + dnsName, "-ext", "san=dns:" + dnsName,
                "-validity", "2", "-storetype", "PKCS12", "-keystore", identityFile(identity).toString(),
                "-storepass", PASSWORD, "-keypass", PASSWORD, "-noprompt").redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) {
            String diagnostics = StreamUtils.copyToString(output, StandardCharsets.UTF_8);
            assertThat(process.waitFor()).as(diagnostics).isZero();
        }
    }

    private static KeyStore identityStore(String identity) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(identityFile(identity))) {
            store.load(input, PASSWORD.toCharArray());
        }
        return store;
    }

    private static KeyStore trustStore(String... identities) throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);
        for (String identity : identities) {
            trust.setCertificateEntry(identity, identityStore(identity).getCertificate(identity));
        }
        return trust;
    }

    private static Path identityFile(String name) {
        return directory.resolve(name + ".p12");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = DataSourceAutoConfiguration.class)
    @ComponentScan(basePackages = {"com.yt.user.controller", "com.yt.user.security", "com.yt.user.service"},
            excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = TestApplication.class))
    static class TestApplication {
    }
}
