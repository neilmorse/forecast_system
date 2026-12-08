package com.yt.data.security;

import com.yt.data.config.ImportRequestLog;
import com.yt.data.web.RequestId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.web.client.DefaultResponseErrorHandler;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AuthorizationClient implements HealthIndicator {
    private static final String CHECK_PATH = "/internal/authorizations/check";
    private static final String READINESS_PATH = "/actuator/health/readiness";
    private final URI endpoint;
    private final RestTemplate http;

    // Implements: [REQ-01] [REQ-02] [AC-25], plan §4 bound mutual TLS calls to the user's authorization service.
    public AuthorizationClient(@Value("${authorization.client.url}") URI authorizationService,
                               @Value("${authorization.client.key-store}") String keyStoreFile,
                               @Value("${authorization.client.key-store-password}") String keyStorePassword,
                               @Value("${authorization.client.trust-store}") String trustStoreFile,
                               @Value("${authorization.client.trust-store-password}") String trustStorePassword,
                               @Value("${authorization.client.connect-timeout-millis}") int connectTimeoutMillis,
                               @Value("${authorization.client.read-timeout-millis}") int readTimeoutMillis)
            throws IOException, GeneralSecurityException {
        Assert.isTrue("https".equalsIgnoreCase(authorizationService.getScheme()) && authorizationService.getHost() != null
                        && authorizationService.getRawUserInfo() == null && authorizationService.getRawQuery() == null
                        && authorizationService.getRawFragment() == null
                        && (authorizationService.getRawPath().isEmpty() || "/".equals(authorizationService.getRawPath())),
                "Authorization service URL must be an HTTPS origin");
        Assert.isTrue(connectTimeoutMillis > 0 && readTimeoutMillis > 0, "Authorization timeouts must be positive");
        endpoint = authorizationService.resolve(CHECK_PATH);
        SSLContext tls = mutualTls(keyStoreFile, keyStorePassword.toCharArray(), trustStoreFile, trustStorePassword.toCharArray());
        SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String method) throws IOException {
                super.prepareConnection(connection, method);
                ((HttpsURLConnection) connection).setSSLSocketFactory(tls.getSocketFactory());
                connection.setInstanceFollowRedirects(false);
            }
        };
        requests.setConnectTimeout(connectTimeoutMillis);
        requests.setReadTimeout(readTimeoutMillis);
        requests.setBufferRequestBody(false);
        http = new RestTemplate(requests);
        http.setErrorHandler(new DefaultResponseErrorHandler() {
            @Override
            public boolean hasError(ClientHttpResponse response) {
                // The caller interprets every status without reading or exposing the upstream error body.
                return false;
            }
        });
    }

    // Implements: [REQ-01] [REQ-02] [AC-25], plan §2–3 only a current 204 authorization allows the operation.
    public void check(Jwt jwt, String scopeId, Action action) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(jwt.getTokenValue());
        headers.set(RequestId.HEADER, RequestId.current());
        Map<String, String> body = new LinkedHashMap<>();
        body.put("scopeId", scopeId);
        body.put("action", action.name());

        int status;
        long started = System.nanoTime();
        try {
            status = http.postForEntity(endpoint, new HttpEntity<>(body, headers), Void.class).getStatusCodeValue();
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Authorization service unavailable", ex);
        } finally {
            ImportRequestLog.authorization(System.nanoTime() - started);
        }
        switch (status) {
            case 204:
                return;
            case 401:
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid user session");
            case 403:
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role or data scope");
            default:
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Authorization service returned HTTP " + status);
        }
    }

    // Implements: [AC-25] [ARCH-08] [ARCH-09]. Use the authorization service's mTLS connection.
    @Override
    public Health health() {
        try {
            int status = http.getForEntity(endpoint.resolve(READINESS_PATH), Void.class).getStatusCodeValue();
            return (status == 200 ? Health.up() : Health.down().withDetail("status", status)).build();
        } catch (RestClientException failure) {
            return Health.down(failure).build();
        }
    }

    public static SSLContext mutualTls(String keyStoreFile, char[] keyPassword, String trustStoreFile, char[] trustPassword)
            throws IOException, GeneralSecurityException {
        KeyStore identity = loadStore(keyStoreFile, keyPassword);
        boolean hasPrivateKey = false;
        for (String alias : Collections.list(identity.aliases())) {
            if (identity.entryInstanceOf(alias, KeyStore.PrivateKeyEntry.class)) {
                hasPrivateKey = true;
                break;
            }
        }
        Assert.state(hasPrivateKey, "Authorization key store must contain the data-service private key");
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(identity, keyPassword);
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(loadStore(trustStoreFile, trustPassword));
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(keys.getKeyManagers(), trust.getTrustManagers(), null);
        return tls;
    }

    private static KeyStore loadStore(String file, char[] password) throws IOException, GeneralSecurityException {
        Assert.hasText(file, "Authorization TLS store file is required");
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream contents = Files.newInputStream(Paths.get(file))) {
            store.load(contents, password);
        }
        Assert.state(store.size() > 0, "Authorization TLS store is empty: " + file);
        return store;
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27]
    public enum Action {
        UPLOAD, PREVIEW, CONFIRM, SUBMIT, QUERY_RESULT, TEACHING_ANALYSIS, LEAD_REVIEW, TEACHER_EDIT, CAMPUS_READ, MANAGE_POLICY, READ_AUDIT, CONFIGURE_MODEL, DOWNLOAD_TEMPLATE, READ_MAPPING, SAVE_MAPPING
    }
}
