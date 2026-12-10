package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportDatabaseSnapshot;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.yt.data.security.AuthorizationClient.Action.PREVIEW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Implements: [REQ-02] [AC-18] [AC-23] [AC-25] [AC-27] [AC-28] [AC-29] [AC-30]
class MappedPreviewTest extends ImportApiTestSupport {
    private static final String CSV = "公司名称,招聘职位,授权来源,实际取得时间,逐行出处\n"
            + "合成公司,设备工程师,合成招聘公告甲,2026-11-26T09:02:00+08:00,合成交付表第 2 行\n";
    private final Jwt creator = Jwt.withTokenValue("preview").header("alg", "RS256").subject("10101").build();

    @Test
    @org.junit.jupiter.api.DisplayName("AC-38 不同工作表分别映射、预览和提交，重复选择返回原批次")
    void commitsEachWorksheetOnce() throws Exception {
        MockMultipartFile file;
        String[] names = {"一月", "二月"};
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook book = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream()) {
            for (String name : names) {
                org.apache.poi.ss.usermodel.Sheet sheet = book.createSheet(name);
                int number = 0;
                for (String line : CSV.replace("设备工程师", name + "工程师").split("\n")) {
                    org.apache.poi.ss.usermodel.Row row = sheet.createRow(number++);
                    String[] cells = line.split(",");
                    for (int i = 0; i < cells.length; i++) row.createCell(i).setCellValue(cells[i]);
                }
            }
            book.write(bytes);
            file = new MockMultipartFile("file", "招聘.xlsx", "application/octet-stream", bytes.toByteArray());
        }
        JsonNode selection = body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(creator)))
                .andExpect(status().isOk()).andReturn());
        assertThat(selection.required("worksheets")).isEqualTo(json.valueToTree(names));
        mvc.perform(multipart(batches()).file(file).param("sheetIndex", "2").with(jwt().jwt(creator)))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_batch WHERE scope_id=?", Integer.class, scopeId)).isZero();
        for (int sheetIndex = 0; sheetIndex < names.length; sheetIndex++) {
            String index = Integer.toString(sheetIndex);
            String id = body(mvc.perform(multipart(batches()).file(file).param("sheetIndex", index).with(jwt().jwt(creator)))
                    .andExpect(status().isCreated()).andReturn()).required("id").textValue();
            saveAliases(id, true);
            ready(id, "2", file, 1);
            submit(id, "3").andExpect(status().isOk());
            JsonNode original = body(mvc.perform(multipart(batches()).file(file).param("sheetIndex", index).with(jwt().jwt(creator)))
                    .andExpect(status().isOk()).andReturn());
            assertThat(original.required("id").textValue()).isEqualTo(id);
        }
        assertThat(jdbc.queryForList("SELECT job_title FROM recruitment_publication WHERE scope_id=?", String.class, scopeId))
                .containsExactlyInAnyOrder("一月工程师", "二月工程师");
    }

    @ParameterizedTest(name = "AC-27/30 {0} 保留映射和当前批次，可用原文件及当前修订重试")
    @ValueSource(strings = {"FILE_MISMATCH", "BATCH_REVISION_CONFLICT"})
    void correctablePreviewErrors(String code) throws Exception {
        String id = upload(csv(CSV));
        saveAliases(id, true);
        Map<String, List<Map<String, Object>>> before = snapshot();
        boolean wrongFile = "FILE_MISMATCH".equals(code);
        error(preview(id, wrongFile ? "2" : "1", csv(wrongFile ? CSV + "\n" : CSV)), 409, code);
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
        ready(id, "2", csv(CSV), 1);
        noFormalWrites();
    }

    @Test
    void ac24CannotCopyOldSalaryAfterItsSourceLosesRetention() throws Exception {
        String baseline = new String(fixture("valid.csv").getBytes(), StandardCharsets.UTF_8);
        long original = historicalPreview(csv(baseline.replace("本科,,,", "本科,,原薪资,")));
        submit(Long.toString(original), "1").andExpect(status().isOk());
        jdbc.update("INSERT INTO scope_source_policy SELECT ?,source_id,can_acquire,retain_fields,display_fields "
                + "FROM scope_source_policy WHERE scope_id=102 AND source_id=202", scopeId);
        String previousUrl = jdbc.queryForObject("SELECT original_url FROM publication_source WHERE scope_id=? "
                + "AND source_publication_number='VALID-001'", String.class, scopeId);
        MockMultipartFile file = csv("公司名称,招聘职位,授权来源,实际取得时间,原始链接,月薪范围\n"
                + "合成企业甲,数据分析助理,合成招聘公告乙,2026-11-26T09:02:00+08:00," + previousUrl + ",新薪资\n");
        String id = upload(file);
        saveTargets(id, "1", new String[]{"companyName", "jobTitle", "sourceChannel", "obtainedAt", "originalUrl", "salary"});
        jdbc.update("UPDATE scope_source_policy SET retain_fields=JSON_REMOVE(retain_fields,"
                + "JSON_UNQUOTE(JSON_SEARCH(retain_fields,'one','salary'))) WHERE scope_id=? AND source_id=201", scopeId);
        error(preview(id, "2", file), 403, "FORBIDDEN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_field_change WHERE scope_id=? AND batch_id=?",
                Integer.class, scopeId, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT revision FROM import_batch WHERE scope_id=? AND id=?",
                Long.class, scopeId, id)).isEqualTo(2L);
        jdbc.update("UPDATE scope_source_policy SET retain_fields=JSON_ARRAY_APPEND(retain_fields,'$','salary') "
                + "WHERE scope_id=? AND source_id=201", scopeId);
        assertThat(body(preview(id, "2", file).andExpect(status().isOk()).andReturn()).required("status").textValue())
                .isEqualTo("REVIEW_REQUIRED");
    }

    @Test
    void ac28RecognizedSourceCanBeSkippedInMapping() throws Exception {
        MockMultipartFile file = csv(CSV);
        String id = upload(file);
        saveAliases(id, false);
        preview(id, "2", file).andExpect(status().isOk());
    }

    @Test
    void ac28MappedButEmptySourceCanBeSubmitted() throws Exception {
        MockMultipartFile file = csv(CSV + "第二家公司,采购员,,2026-11-26T10:00:00+08:00,合成交付表第 3 行\n");
        String id = upload(file);
        saveAliases(id, true);
        preview(id, "2", file).andExpect(status().isOk());
        submit(id, "3").andExpect(status().isOk());
    }

    @ParameterizedTest(name = "AC-27/29 同批 {0} 预览保存行与匹配快照，提交才写正式记录")
    @ValueSource(strings = {"valid.csv", "valid.xlsx"})
    void previewsAndSubmitsSameBatch(String filename) throws Exception {
        MockMultipartFile file = fixture(filename);
        String id = upload(file);
        confirmPrefilledMapping(id);
        ready(id, "2", file, 2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_row WHERE scope_id=? AND batch_id=? AND action='INSERT' "
                + "AND JSON_LENGTH(match_snapshot,'$.identifiers')=2", Integer.class, scopeId, id)).isEqualTo(2);
        noFormalWrites();
        JsonNode committed = body(submit(id, "3").andExpect(status().isOk()).andReturn());
        assertThat(committed.required("status").textValue()).isEqualTo("COMMITTED");
        assertThat(committed.required("id").textValue()).isEqualTo(id);
    }

    @ParameterizedTest(name = "AC-28/30 {0} 的当前修订提交前必须生成预览")
    @ValueSource(strings = {"MAPPING_REQUIRED", "PENDING_VALIDATION"})
    void submitRequiresPreview(String state) throws Exception {
        String id = upload(csv(CSV));
        String revision = "1";
        if ("PENDING_VALIDATION".equals(state)) {
            saveAliases(id, true);
            revision = "2";
        }
        Map<String, List<Map<String, Object>>> before = snapshot();
        error(submit(id, revision), 409, "PREVIEW_REQUIRED");
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
        noFormalWrites();
    }

    @Test
    void ac30StaleSubmitAfterSavingMappingReturnsRevisionConflict() throws Exception {
        String id = upload(csv(CSV));
        saveAliases(id, true);
        error(submit(id, "1"), 409, "BATCH_REVISION_CONFLICT");
        noFormalWrites();
    }

    @Test
    void ac25RevocationAtLockedPreviewCheckPreservesTheBatch() throws Exception {
        String id = upload(csv(CSV));
        saveAliases(id, true);
        Map<String, List<Map<String, Object>>> before = snapshot();
        doNothing().doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN))
                .when(authorization).check(creator, Long.toString(scopeId), PREVIEW);
        assertThat(error(preview(id, "2", csv(CSV)), 403, "FORBIDDEN").has("batchId")).isFalse();
        verify(authorization, times(2)).check(creator, Long.toString(scopeId), PREVIEW);
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
        noFormalWrites();
    }

    @Test
    void ac27ReparseRefreshesOnlyAuthorizedSamplesForConfirmedAliases() throws Exception {
        String id = upload(csv(CSV));
        saveAliases(id, true);
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY('companyName','sourceChannel') "
                + "WHERE scope_id=? AND source_id=201", scopeId);
        ready(id, "2", csv(CSV), 1);
        JsonNode view = body(mvc.perform(get(batches() + "/" + id + "/mapping").with(jwt().jwt(creator)))
                .andExpect(status().isOk()).andReturn());
        assertThat(view.at("/columns/0/sampleValues/0").textValue()).isEqualTo("合成公司");
        assertThat(view.at("/columns/1/sampleValues")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT samples FROM import_column_mapping WHERE scope_id=? AND batch_id=? "
                + "AND source_index=2", String.class, scopeId, id)).isEqualTo("[]");
        noFormalWrites();
    }

    @Test
    void ac30ConcurrentPreviewsOfOneRevisionAdvanceOnlyOnce() throws Exception {
        String id = upload(csv(CSV));
        saveAliases(id, true);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> responses = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                responses.add(pool.submit(() -> {
                    start.await();
                    MvcResult result = preview(id, "2", csv(CSV)).andReturn();
                    int status = result.getResponse().getStatus();
                    if (status == 409) {
                        assertThat(body(result).required("code").textValue()).isEqualTo("BATCH_REVISION_CONFLICT");
                    }
                    return status;
                }));
            }
            start.countDown();
            assertThat(Arrays.asList(responses.get(0).get(15, TimeUnit.SECONDS), responses.get(1).get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
            assertThat(jdbc.queryForObject("SELECT revision FROM import_batch WHERE scope_id=? AND id=?", Long.class, scopeId, id))
                    .isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM import_row WHERE scope_id=? AND batch_id=?", Integer.class, scopeId, id))
                    .isOne();
            noFormalWrites();
        } finally {
            pool.shutdownNow();
        }
    }

    @ParameterizedTest(name = "AC-30 同批重传并原子替换旧预览，原出处保持一致 {0}")
    @ValueSource(booleans = {true, false})
    void rebuildsPreviewAndKeepsOnlyMatchingConfirmations(boolean sameEvidence) throws Exception {
        long original = historicalPreview(fixture("valid.csv"));
        submit(Long.toString(original), "1").andExpect(status().isOk());
        jdbc.update("UPDATE scope_source_policy SET retain_fields=JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), "
                + "display_fields=JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') WHERE scope_id=? AND source_id=201", scopeId);
        MockMultipartFile file = csv("公司名称,招聘职位,授权来源,实际取得时间,逐行出处,发布编号,招聘人数,地点\n"
                + "合成企业甲,数据分析助理,合成招聘公告甲,2026-11-26T09:02:00+08:00,人数勘误,VALID-001,5,合成地区甲\n");
        String id = upload(file);
        String[] fields = {"companyName", "jobTitle", "sourceChannel", "obtainedAt", "provenance",
                "sourcePublicationNumber", "headcount", null};
        saveTargets(id, "1", fields);
        assertThat(body(preview(id, "2", file).andExpect(status().isOk()).andReturn()).required("status").textValue())
                .isEqualTo("REVIEW_REQUIRED");
        ObjectNode confirmation = json.createObjectNode().put("revision", "3");
        confirmation.putArray("confirmations").addObject().put("rowNumber", 2).put("field", "headcount").put("basis", "核对勘误");
        mvc.perform(put(batches() + "/" + id + "/confirmations").with(jwt().jwt(creator))
                .contentType(MediaType.APPLICATION_JSON).content(confirmation.toString())).andExpect(status().isOk());
        String query = "SELECT confirmed_by,confirmed_at,basis FROM import_field_change WHERE scope_id=? AND batch_id=? AND field_code='headcount'";
        Map<String, Object> confirmed = jdbc.queryForMap(query, scopeId, id);
        fields[4] = sameEvidence ? "provenance" : null;
        fields[7] = sameEvidence ? "region" : "provenance";
        saveTargets(id, "4", fields);
        JsonNode rebuilt = body(preview(id, "5", file).andExpect(status().isOk()).andReturn());
        assertThat(rebuilt.required("status").textValue()).isEqualTo(sameEvidence ? "READY" : "REVIEW_REQUIRED");
        assertThat(rebuilt.required("revision").textValue()).isEqualTo("6");
        Map<String, Object> after = jdbc.queryForMap(query, scopeId, id);
        if (sameEvidence) {
            assertThat(after).isEqualTo(confirmed);
        } else {
            assertThat(after.values()).containsOnlyNulls();
        }
        assertThat(jdbc.queryForObject("SELECT headcount FROM recruitment_publication WHERE scope_id=? AND company_name='合成企业甲'",
                String.class, scopeId)).isEqualTo("3");
    }

    @ParameterizedTest(name = "AC-18/28 {0} 全角空白的必填字段在预览中返回行号和字段")
    @EnumSource(Format.class)
    void rejectsIdeographicSpaceInRequiredFields(Format format) throws Exception {
        JsonNode samples = ImportCaseFiles.load();
        ((ObjectNode) samples.required("rows").required("first")).put("companyName", "　");
        ((ObjectNode) samples.required("rows").required("differentIdentifiers")).put("jobTitle", "　");
        ((ObjectNode) samples.required("cases")).putObject("blank").putObject("files")
                .putArray("upload").add("first").add("differentIdentifiers");
        byte[] bytes = ImportCaseFiles.generate(samples, "blank", format).get("upload");
        String filename = format == Format.CSV ? "standard.csv" : "standard.xlsx";
        MockMultipartFile file = new MockMultipartFile("file", filename, "application/octet-stream", bytes);
        String id = upload(file);
        confirmPrefilledMapping(id);
        JsonNode result = error(preview(id, "2", file), 422, "UNPROCESSABLE_ENTITY");
        assertThat(result.at("/issues/0/rowNumber").intValue()).isEqualTo(2);
        assertThat(result.at("/issues/0/field").textValue()).isEqualTo("companyName");
        assertThat(result.at("/issues/1/rowNumber").intValue()).isEqualTo(3);
        assertThat(result.at("/issues/1/field").textValue()).isEqualTo("jobTitle");
        noFormalWrites();
    }

    private void confirmPrefilledMapping(String id) throws Exception {
        JsonNode mapping = body(mvc.perform(get(batches() + "/" + id + "/mapping").with(jwt().jwt(creator)))
                .andExpect(status().isOk()).andReturn());
        ObjectNode request = json.createObjectNode().put("revision", "1");
        ArrayNode columns = request.putArray("columns");
        mapping.required("columns").forEach(col -> columns.addObject().put("sourceIndex", col.required("sourceIndex").intValue())
                .set("targetField", col.required("targetField")));
        save(id, request);
    }

    private void ready(String id, String revision, MockMultipartFile file, int inserts) throws Exception {
        JsonNode result = body(preview(id, revision, file).andExpect(status().isOk()).andReturn());
        assertThat(result.required("id").textValue()).isEqualTo(id);
        assertThat(result.required("revision").textValue()).isEqualTo("3");
        assertThat(result.required("status").textValue()).isEqualTo("READY");
        assertThat(result.at("/counts/insert").intValue()).isEqualTo(inserts);
    }

    private ObjectNode error(ResultActions result, int statusCode, String code) throws Exception {
        ObjectNode response = (ObjectNode) body(result.andExpect(status().is(statusCode)).andReturn());
        assertThat(response.required("requestId").textValue()).isNotBlank();
        assertThat(response.required("code").textValue()).isEqualTo(code);
        return response;
    }

    private Map<String, List<Map<String, Object>>> snapshot() {
        Map<String, List<Map<String, Object>>> snapshot = ImportDatabaseSnapshot.capture(jdbc, scopeId);
        snapshot.put("import_column_mapping", jdbc.queryForList("SELECT * FROM import_column_mapping WHERE scope_id=? ORDER BY batch_id,source_index", scopeId));
        return snapshot;
    }

    private void noFormalWrites() {
        for (String table : Arrays.asList("recruitment_publication", "publication_source", "publication_identifier",
                "publication_field_source", "successful_import")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE scope_id=?", Integer.class, scopeId))
                    .as(table).isZero();
        }
    }

    private void saveAliases(String id, boolean includeSource) throws Exception {
        saveTargets(id, "1", new String[]{"companyName", "jobTitle", includeSource ? "sourceChannel" : null, "obtainedAt", "provenance"});
    }

    private void saveTargets(String id, String revision, String[] targets) throws Exception {
        ObjectNode request = json.createObjectNode().put("revision", revision);
        ArrayNode columns = request.putArray("columns");
        for (int i = 0; i < targets.length; i++) {
            columns.addObject().put("sourceIndex", i + 1).put("targetField", targets[i]);
        }
        save(id, request);
    }

    private void save(String id, ObjectNode request) throws Exception {
        mvc.perform(put(batches() + "/" + id + "/mapping").with(jwt().jwt(creator))
                .contentType(MediaType.APPLICATION_JSON).content(request.toString())).andExpect(status().isOk());
    }

    private ResultActions submit(String id, String revision) throws Exception {
        return mvc.perform(post(batches() + "/" + id + "/submit").with(jwt().jwt(creator))
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("revision", revision).toString()));
    }

    private ResultActions preview(String id, String revision, MockMultipartFile file) throws Exception {
        return mvc.perform(multipart(batches() + "/" + id + "/preview").file(file).param("revision", revision).with(jwt().jwt(creator)));
    }

    private String upload(MockMultipartFile file) throws Exception {
        return body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(creator)))
                .andExpect(status().isCreated()).andReturn()).required("id").textValue();
    }

    private MockMultipartFile csv(String value) {
        return new MockMultipartFile("file", "aliases.csv", "text/csv", value.getBytes(StandardCharsets.UTF_8));
    }
}
