package com.yt.data.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.util.StreamUtils.copyToString;

public final class UploadChainTestSupport implements AutoCloseable {
    static final String BOUNDARY = "forcast-synthetic-multipart-boundary";
    private final String base = System.getenv("UPLOAD_CHAIN_TEST_URL");
    private final ObjectMapper json = new ObjectMapper();
    private final SSLContext tls;
    private final String token;
    private final long analyst;
    private final JdbcTemplate data;
    private final JdbcTemplate users;
    private final long scope = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);

    public UploadChainTestSupport() throws Exception {
        tls = trustCertificate();
        byte[] credentials = json.writeValueAsBytes(json.createObjectNode()
                .put("username", System.getenv("UPLOAD_CHAIN_TEST_USERNAME"))
                .put("password", System.getenv("UPLOAD_CHAIN_TEST_PASSWORD")));
        JsonNode session = request("POST", "/api/session", "application/json", credentials, null).json(200);
        token = session.required("accessToken").textValue();
        analyst = session.required("session").required("userId").asLong();
        data = new JdbcTemplate(new DriverManagerDataSource(System.getenv("DATA_DB_TEST_URL"),
                "data_service", System.getenv("DATA_DB_TEST_PASSWORD")));
        assertThat(data.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        users = ImportDatabaseSnapshot.userDatabase();
        data.update("INSERT INTO scope_control (scope_id) VALUES (?)", scope);
        data.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), "
                + "JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') FROM scope_source_policy WHERE scope_id=101 AND source_id=201", scope);
        users.update("INSERT INTO auth_scope (id, label) VALUES (?, '合成上传检查')", scope);
        users.update("INSERT INTO scope_grant (user_id, scope_id) VALUES (?, ?)", analyst, scope);
    }

    public long scope() {
        return scope;
    }

    public JdbcTemplate data() {
        return data;
    }

    public String batches() {
        return "/api/scopes/" + scope + "/import-batches";
    }

    public UploadResponse upload(String filename, byte[] file) throws IOException {
        return upload(batches(), filename, file);
    }

    // Implements: [AC-24] [AC-27] [AC-30]. Use the saved revision and the original file at the public ingress.
    public UploadResponse preview(String path, String revision, String filename, byte[] file) throws IOException {
        return upload(path + "/preview?revision=" + revision, filename, file);
    }

    public static ObjectNode selections(JsonNode mapping) {
        ObjectNode body = JsonNodeFactory.instance.objectNode().put("revision", mapping.required("revision").textValue());
        ArrayNode columns = body.putArray("columns");
        mapping.required("columns").forEach(column -> columns.addObject().put("sourceIndex", column.required("sourceIndex").asInt())
                .set("targetField", column.required("targetField")));
        return body;
    }

    public UploadResponse mapAndPreview(JsonNode batch, String filename, byte[] file) throws IOException {
        String path = batches() + "/" + batch.required("id").textValue();
        JsonNode mapping = request("GET", path + "/mapping", null).json(200);
        JsonNode saved = request("PUT", path + "/mapping", selections(mapping)).json(200);
        return preview(path, saved.required("revision").textValue(), filename, file);
    }

    private UploadResponse upload(String path, String filename, byte[] file) throws IOException {
        byte[] prefix = partStart(filename);
        byte[] end = ("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] body = Arrays.copyOf(prefix, prefix.length + file.length + end.length);
        System.arraycopy(file, 0, body, prefix.length, file.length);
        System.arraycopy(end, 0, body, prefix.length + file.length, end.length);
        return request("POST", path, "multipart/form-data; boundary=" + BOUNDARY, body, token);
    }

    public UploadResponse request(String method, String path, JsonNode body) throws IOException {
        return request(method, path, "application/json", body == null ? null : json.writeValueAsBytes(body), token);
    }

    private UploadResponse request(String method, String path, String type, byte[] body, String bearer) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) URI.create(base + path).toURL().openConnection();
        connection.setSSLSocketFactory(tls.getSocketFactory());
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(15000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Accept", "application/json");
        if (bearer != null) {
            connection.setRequestProperty("Authorization", "Bearer " + bearer);
        }
        try {
            if (body != null) {
                connection.setRequestProperty("Content-Type", type);
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body);
                }
            }
            int status = connection.getResponseCode();
            try (InputStream content = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
                return new UploadResponse(status, content == null ? "" : copyToString(content, StandardCharsets.UTF_8),
                        connection.getHeaderField("X-Request-Id"));
            }
        } finally {
            connection.disconnect();
        }
    }

    SSLSocket startUpload(long declaredLength, boolean expectContinue) throws IOException {
        return startUpload(batches(), declaredLength, expectContinue);
    }

    SSLSocket startUpload(String path, long declaredLength, boolean expectContinue) throws IOException {
        URI origin = URI.create(base);
        SSLSocket socket = (SSLSocket) tls.getSocketFactory().createSocket(origin.getHost(), origin.getPort());
        try {
            socket.setSoTimeout(10000);
            javax.net.ssl.SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            String headers = "POST " + path + " HTTP/1.1\r\nHost: " + origin.getAuthority()
                    + "\r\nAuthorization: Bearer " + token + "\r\nContent-Type: multipart/form-data; boundary=" + BOUNDARY
                    + "\r\nContent-Length: " + declaredLength + "\r\nConnection: close\r\n"
                    + (expectContinue ? "Expect: 100-continue\r\n" : "") + "\r\n";
            socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return socket;
        } catch (IOException failure) {
            socket.close();
            throw failure;
        }
    }

    static byte[] partStart(String filename) {
        return ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    public String compose(String... arguments) throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList("docker", "compose", "--project-name",
                System.getenv("UPLOAD_CHAIN_TEST_PROJECT"), "--env-file", System.getenv("UPLOAD_CHAIN_TEST_COMPOSE_ENV"),
                "-f", "deploy/compose.yaml"));
        String override = System.getenv("UPLOAD_CHAIN_TEST_COMPOSE_OVERRIDE");
        if (override != null && !override.isEmpty()) {
            command.addAll(Arrays.asList("-f", override));
        }
        command.addAll(Arrays.asList(arguments));
        Process process = new ProcessBuilder(command).directory(Paths.get("..", "..").toFile()).redirectErrorStream(true).start();
        try (InputStream output = process.getInputStream()) {
            String result = copyToString(output, StandardCharsets.UTF_8);
            assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as(result).isZero();
            return result;
        } finally {
            process.destroy();
        }
    }

    public void assertCredentialsAbsentFrom(String logs) {
        assertThat(logs.contains(token)).as("日志包含 JWT").isFalse();
        assertThat(logs.contains(System.getenv("UPLOAD_CHAIN_TEST_USERNAME"))).as("日志包含登录账号").isFalse();
        assertThat(logs.contains(System.getenv("UPLOAD_CHAIN_TEST_PASSWORD"))).as("日志包含登录凭据").isFalse();
    }

    public void assertNoRetainedUpload(String marker) throws Exception {
        for (String service : Arrays.asList("nginx", "gateway-service", "data-service")) {
            String hits = compose("exec", "-T", service, "sh", "-c",
                    "for dir in /tmp /var/cache/nginx /run/upload-body /run/multipart; do "
                    + "if [ -d \"$dir\" ]; then find \"$dir\" -type f -exec grep -al -- \"$1\" {} +; fi; done; true",
                    "scan", marker);
            assertThat(hits).as("暂存或持久文件中的合成标记，服务 %s", service).isBlank();
        }
        assertThat(compose("exec", "-T", "data-service", "find", "/run/multipart", "-type", "f")).isBlank();
        assertThat(compose("logs", "--no-color", "nginx", "gateway-service", "data-service")).doesNotContain(marker);
    }

    @Override
    public void close() {
        for (String table : Arrays.asList("successful_import", "import_column_mapping", "import_field_change", "publication_field_source",
                "publication_identifier", "publication_source", "import_row", "import_batch", "recruitment_publication",
                "scope_source_policy", "scope_control")) {
            data.update("DELETE FROM " + table + " WHERE scope_id=?", scope);
        }
        users.update("DELETE FROM scope_grant WHERE scope_id=? AND user_id=?", scope, analyst);
        users.update("DELETE FROM auth_scope WHERE id=?", scope);
    }

    private static SSLContext trustCertificate() throws Exception {
        KeyStore trust = KeyStore.getInstance(KeyStore.getDefaultType());
        trust.load(null, null);
        try (InputStream file = Files.newInputStream(Paths.get(System.getenv("UPLOAD_CHAIN_TEST_CERTIFICATE")))) {
            trust.setCertificateEntry("nginx", CertificateFactory.getInstance("X.509").generateCertificate(file));
        }
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trust);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return context;
    }

    public final class UploadResponse {
        public final int status;
        public final String body;
        public final String requestId;

        private UploadResponse(int status, String body, String requestId) {
            this.status = status;
            this.body = body;
            this.requestId = requestId;
        }

        public JsonNode json(int expected) throws IOException {
            assertThat(status).as(body).isEqualTo(expected);
            return json.readTree(body);
        }
    }
}
