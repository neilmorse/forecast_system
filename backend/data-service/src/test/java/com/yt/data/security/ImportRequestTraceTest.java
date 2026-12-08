package com.yt.data.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.UploadChainTestSupport;
import com.yt.data.parse.UploadChainTestSupport.UploadResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "UPLOAD_CHAIN_TEST_URL", matches = ".+")
class ImportRequestTraceTest {
    private static final String PAGE = "?page=1&size=20";
    private static final String FILENAME = "synthetic-trace-file.csv";
    private static final String BASIS = "synthetic-trace-confirmation-basis";
    private final ObjectMapper json = new ObjectMapper();

    // Verifies: [AC-24] [AC-25] [INV-01] [ARCH-09].
    @Test
    @DisplayName("AC-24/25 导入成功与越权拒绝均可用请求 ID 关联，日志不披露敏感内容")
    void correlatesAuthorizedImportAndDeniedRequestWithoutDisclosingContent() throws Exception {
        try (UploadChainTestSupport chain = new UploadChainTestSupport()) {
            byte[] baseline = ImportCaseFiles.generate(ImportCaseFiles.load(), "same-successful-file",
                    ImportCaseFiles.Format.CSV).get("original");
            JsonNode original = chain.mapAndPreview(chain.upload("original.csv", baseline).json(201), "original.csv", baseline).json(200);
            chain.request("POST", chain.batches() + "/" + original.required("id").textValue() + "/submit",
                    json.createObjectNode().set("revision", original.required("revision"))).json(200);

            byte[] file = Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", "privacy.csv"));
            UploadResponse uploaded = chain.upload(FILENAME, file);
            JsonNode preview = chain.mapAndPreview(uploaded.json(201), FILENAME, file).json(200);
            String id = preview.required("id").textValue();
            String path = chain.batches() + "/" + id;
            JsonNode update = chain.request("GET", path + "/rows" + PAGE, null)
                    .json(200).required("items").get(0);
            ObjectNode request = json.createObjectNode().put("revision", preview.required("revision").textValue());
            ArrayNode confirmations = request.putArray("confirmations");
            for (JsonNode change : update.required("changes")) {
                confirmations.addObject().put("rowNumber", 2).put("field", change.required("field").textValue())
                        .put("basis", BASIS);
            }
            UploadResponse confirmed = chain.request("PUT", path + "/confirmations", request);
            assertThat(confirmed.json(200).required("status").textValue()).isEqualTo("READY");
            UploadResponse denied = chain.request("GET", "/api/scopes/" + Long.MAX_VALUE + "/import-batches" + PAGE, null);
            assertThat(denied.json(403).has("batchId")).isFalse();
            assertThat(denied.json(403).required("requestId").textValue()).isEqualTo(denied.requestId);

            String logs = chain.compose("logs", "--no-color", "nginx", "gateway-service", "data-service", "user-service");
            chain.assertCredentialsAbsentFrom(logs);
            for (String marker : new String[] {FILENAME, BASIS, "privacy-contact-ac24@example.test", "合成隐私核验技能"}) {
                assertThat(logs.contains(marker)).as("日志包含合成文件或核验依据标记").isFalse();
            }
            assertTrace(logs, uploaded.requestId, 201, 204, " batchId=" + id + " rows=0", true);
            assertTrace(logs, confirmed.requestId, 200, 204, " batchId=" + id + " rows=2", false);
            assertTrace(logs, denied.requestId, 403, 403, " batchId=- rows=-", false);
        }
    }

    private static void assertTrace(String logs, String requestId, int result, int authorizationResult,
                                    String batch, boolean parsed) {
        assertThat(requestId).isEqualTo(UUID.fromString(requestId).toString());
        assertLine(logs, "service=gateway-service requestId=" + requestId + " result=" + result + " elapsedMs=\\d+");
        assertLine(logs, "service=user-service requestId=" + requestId + " result=" + authorizationResult + " elapsedMs=\\d+");
        assertLine(logs, "service=data-service requestId=" + requestId + " result=" + result + batch
                + " elapsedMs=\\d+ authorizationMs=\\d+ parseMs=" + (parsed ? "\\d+" : "-"));
    }

    private static void assertLine(String logs, String expected) {
        assertThat(Pattern.compile(expected + "(?:\\s|$)").matcher(logs).find()).as(expected).isTrue();
    }
}
