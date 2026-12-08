package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.parse.UploadChainTestSupport;
import com.yt.data.parse.UploadChainTestSupport.UploadResponse;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "UPLOAD_CHAIN_TEST_URL", matches = ".+")
class ImportPrivacyTest {
    private static final String CONTACT = "privacy-contact-ac24@example.test";
    private static final String RETAIN_ONLY = "合成仅留存薪资";
    private static final String DISPLAY_ONLY = "合成仅展示地区";
    private static final String BASIS = "合成核验依据";
    private static final String PAGE = "?page=1&size=20";
    private final ObjectMapper json = new ObjectMapper();

    // Verifies: [REQ-01] [REQ-02] [AC-24] [AC-25] [INV-01] [INV-07].
    @ParameterizedTest(name = "AC-24/25 {0} 仅留存获准字段，审查、核验和查询只展示获准内容")
    @EnumSource(Format.class)
    void projectsAuthorizedFieldsFromUploadThroughPublication(Format format) throws Exception {
        String extension = format.name().toLowerCase(Locale.ROOT);
        byte[] file = Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", "privacy." + extension));
        try (UploadChainTestSupport chain = new UploadChainTestSupport()) {
            JdbcTemplate db = chain.data();
            long scope = chain.scope();
            applySourceProjection(db, scope);
            seedExistingPublication(chain, format, extension);

            String invalidName = "invalid." + extension;
            byte[] invalid = invalidHeadcount(file, format);
            JsonNode invalidBatch = safe(chain.upload(invalidName, invalid), 201);
            JsonNode rejected = safe(chain.mapAndPreview(invalidBatch, invalidName, invalid), 422);
            String rejectedPath = chain.batches() + "/" + rejected.required("batchId").textValue();
            assertThat(safe(chain.request("GET", rejectedPath, null), 200).required("status").textValue()).isEqualTo("REJECTED");
            JsonNode issue = rows(chain, rejectedPath).get(0).required("issues").get(0);
            assertThat(issue.required("rowNumber").intValue()).isEqualTo(2);
            assertThat(issue.required("field").textValue()).isEqualTo("headcount");
            assertThat(db.queryForObject("SELECT COUNT(*) FROM recruitment_publication WHERE scope_id=?", Integer.class, scope))
                    .isEqualTo(1);

            String filename = "privacy." + extension;
            JsonNode created = safe(chain.upload(filename, file), 201);
            String mappingPath = chain.batches() + "/" + created.required("id").textValue() + "/mapping";
            JsonNode mapping = safe(chain.request("GET", mappingPath, null), 200);
            JsonNode saved = safe(chain.request("PUT", mappingPath, UploadChainTestSupport.selections(mapping)), 200);
            String previewPath = chain.batches() + "/" + created.required("id").textValue();
            String revision = saved.required("revision").textValue();
            assertThat(safe(chain.preview(previewPath, revision, filename, invalid), 409).required("code").textValue())
                    .isEqualTo("FILE_MISMATCH");
            JsonNode preview = safe(chain.preview(previewPath, revision, filename, file), 200);
            assertThat(preview.required("status").textValue()).isEqualTo("REVIEW_REQUIRED");
            String id = preview.required("id").textValue();
            String path = chain.batches() + "/" + id;
            // Implements: [AC-24] [AC-27] [AC-29] [AC-30]. Clear superseded skill samples in the same revision.
            JsonNode beforeChange = safe(chain.request("GET", mappingPath, null), 200);
            ObjectNode edit = UploadChainTestSupport.selections(beforeChange);
            int skillIndex = -1;
            for (int i = 0; i < edit.required("columns").size(); i++) {
                ObjectNode column = (ObjectNode) edit.required("columns").get(i);
                if ("skillRequirements".equals(column.path("targetField").asText())) {
                    skillIndex = i;
                    column.putNull("targetField");
                }
            }
            assertThat(skillIndex).isNotNegative();
            JsonNode changed = safe(chain.request("PUT", mappingPath, edit), 200);
            assertThat(changed.required("columns").get(skillIndex).required("sampleValues")).isEmpty();
            assertThat(db.queryForObject("SELECT CAST(samples AS CHAR) FROM import_column_mapping "
                    + "WHERE scope_id=? AND batch_id=? AND source_index=?", String.class, scope, id, skillIndex + 1)).isEqualTo("[]");
            edit = UploadChainTestSupport.selections(beforeChange);
            edit.set("revision", changed.required("revision"));
            JsonNode restored = safe(chain.request("PUT", mappingPath, edit), 200);
            preview = safe(chain.preview(path, restored.required("revision").textValue(), filename, file), 200);
            JsonNode decisions = rows(chain, path);
            JsonNode update = decisions.get(0);
            JsonNode insert = decisions.get(1);
            assertThat(insert.required("missingAnalysisFields").toString()).doesNotContain("salary");
            assertThat(update.required("action").textValue()).isEqualTo("UPDATE");
            assertThat(insert.required("action").textValue()).isEqualTo("INSERT");
            assertThat(insert.required("fields").required("descriptionExcerpt").textValue()).isEqualTo("合成隐私核验技能");
            assertThat(insert.required("fields").required("skillRequirements").textValue()).isEqualTo("合成隐私核验技能");
            assertThat(insert.required("sources").get(0).required("provenance").textValue()).isEqualTo("合成隐私岗位出处");
            JsonNode difference = headcountChange(update);
            assertThat(difference.required("previousValue").textValue()).isEqualTo("3");
            assertThat(difference.required("proposedValue").textValue()).isEqualTo("5");
            assertThat(db.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(fields, '$.salary')) "
                    + "FROM import_row WHERE scope_id=? AND batch_id=? AND `row_number`=3", String.class, scope, id))
                    .isEqualTo(RETAIN_ONLY);

            ObjectNode request = json.createObjectNode().put("revision", preview.required("revision").textValue());
            ArrayNode confirmations = request.putArray("confirmations");
            for (JsonNode change : update.required("changes")) {
                confirmations.addObject().put("rowNumber", 2).put("field", change.required("field").textValue()).put("basis", BASIS);
            }
            JsonNode confirmed = safe(chain.request("PUT", path + "/confirmations", request), 200);
            assertThat(confirmed.required("status").textValue()).isEqualTo("READY");
            assertThat(headcountChange(rows(chain, path).get(0)).required("confirmation").required("basis").textValue())
                    .isEqualTo(BASIS);

            ObjectNode submit = json.createObjectNode().put("revision", confirmed.required("revision").textValue());
            request.set("revision", submit.required("revision"));
            Map<String, List<Map<String, Object>>> beforeDenial = ImportDatabaseSnapshot.capture(db, scope);
            setHeadcountVisibility(db, scope, false);
            assertThat(rows(chain, path).get(0).required("changes").findValuesAsText("field")).doesNotContain("headcount");
            assertThat(safe(chain.request("PUT", path + "/confirmations", request), 403).has("batchId")).isFalse();
            assertThat(safe(chain.request("POST", path + "/submit", submit), 403).has("batchId")).isFalse();
            assertThat(ImportDatabaseSnapshot.capture(db, scope)).usingRecursiveComparison().isEqualTo(beforeDenial);

            setHeadcountVisibility(db, scope, true);
            JsonNode committed = safe(chain.request("POST", path + "/submit", submit), 200);
            assertThat(committed.required("status").textValue()).isEqualTo("COMMITTED");
            assertThat(committed.required("counts").required("insert").asInt()).isEqualTo(1);
            assertThat(committed.required("counts").required("update").asInt()).isEqualTo(1);
            assertThat(safe(chain.request("GET", chain.batches() + PAGE, null), 200).required("total").asInt()).isEqualTo(3);
            JsonNode row = rows(chain, path).get(1);
            String publications = "/api/scopes/" + scope + "/recruitment-publications";
            assertThat(safe(chain.request("GET", publications + PAGE, null), 200).required("total").asInt()).isEqualTo(2);
            JsonNode publication = safe(chain.request("GET", publications + "/" + row.required("publicationId").textValue(), null), 200);
            assertThat(publication.required("fields").required("descriptionExcerpt").textValue()).isEqualTo("合成隐私核验技能");
            assertThat(publication.required("sources").get(0).required("provenance").textValue()).isEqualTo("合成隐私岗位出处");
            assertThat(db.queryForObject("SELECT salary FROM recruitment_publication WHERE scope_id=? AND id=?",
                    String.class, scope, row.required("publicationId").textValue())).isEqualTo(RETAIN_ONLY);
            assertThat(ImportDatabaseSnapshot.capture(db, scope).toString()).doesNotContain(CONTACT, DISPLAY_ONLY);
            chain.assertNoRetainedUpload(CONTACT);
        }
    }

    private void seedExistingPublication(UploadChainTestSupport chain, Format format, String extension) throws Exception {
        byte[] baseline = ImportCaseFiles.generate(ImportCaseFiles.load(), "same-successful-file", format).get("original");
        String filename = "original." + extension;
        JsonNode original = safe(chain.mapAndPreview(safe(chain.upload(filename, baseline), 201), filename, baseline), 200);
        safe(chain.request("POST", chain.batches() + "/" + original.required("id").textValue() + "/submit",
                json.createObjectNode().set("revision", original.required("revision"))), 200);
    }

    private static void applySourceProjection(JdbcTemplate db, long scope) {
        assertThat(db.update("UPDATE scope_source_policy SET "
                + "retain_fields=JSON_REMOVE(retain_fields,JSON_UNQUOTE(JSON_SEARCH(retain_fields,'one','region'))), "
                + "display_fields=JSON_REMOVE(display_fields,JSON_UNQUOTE(JSON_SEARCH(display_fields,'one','salary'))) "
                + "WHERE scope_id=? AND source_id=201", scope)).isEqualTo(1);
    }

    private static void setHeadcountVisibility(JdbcTemplate db, long scope, boolean visible) {
        new TransactionTemplate(new DataSourceTransactionManager(db.getDataSource())).executeWithoutResult(transaction -> {
            assertThat(db.queryForObject("SELECT scope_id FROM scope_control WHERE scope_id=? FOR UPDATE",
                    Long.class, scope)).isEqualTo(scope);
            String update = visible ? "JSON_ARRAY_APPEND(display_fields,'$','headcount')"
                    : "JSON_REMOVE(display_fields,JSON_UNQUOTE(JSON_SEARCH(display_fields,'one','headcount')))";
            assertThat(db.update("UPDATE scope_source_policy SET display_fields=" + update + " WHERE scope_id=? AND source_id=201",
                    scope)).isEqualTo(1);
        });
    }

    private static JsonNode rows(UploadChainTestSupport chain, String path) throws IOException {
        return safe(chain.request("GET", path + "/rows" + PAGE, null), 200).required("items");
    }

    private static JsonNode headcountChange(JsonNode row) {
        for (JsonNode change : row.required("changes")) {
            if (change.required("field").textValue().equals("headcount")) {
                return change;
            }
        }
        throw new AssertionError("预览缺少招聘人数差异");
    }

    private static JsonNode safe(UploadResponse response, int expected) throws IOException {
        assertThat(response.body).doesNotContain(CONTACT, RETAIN_ONLY, DISPLAY_ONLY);
        return response.json(expected);
    }

    private static byte[] invalidHeadcount(byte[] file, Format format) throws IOException {
        if (format == Format.CSV) {
            String csv = new String(file, StandardCharsets.UTF_8);
            String invalid = csv.replace(",5,合成统计技能", ",1.5,合成统计技能");
            assertThat(invalid).isNotEqualTo(csv);
            return invalid.getBytes(StandardCharsets.UTF_8);
        }
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(file), false);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Row row = workbook.getSheetAt(0).getRow(1);
            row.removeCell(row.getCell(13));
            row.createCell(13).setCellValue("1.5");
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }
}
