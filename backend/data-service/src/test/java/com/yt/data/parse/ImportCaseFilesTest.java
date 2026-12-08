package com.yt.data.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ImportRowValidator;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ImportCaseFilesTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    // Verifies: [AC-19] [AC-20] [AC-21] [AC-22] [AC-26]
    @ParameterizedTest(name = "{0} Excel 与 CSV 的逻辑行和预期行决策可逐案核对")
    @MethodSource("reviewCases")
    void eachReviewCaseHasEquivalentUploadFiles(String description, JsonNode fixture, String caseName) throws IOException {
        JsonNode reviewCase = fixture.required("cases").required(caseName);
        Map<String, byte[]> excel = ImportCaseFiles.generate(fixture, caseName, Format.XLSX);
        Map<String, byte[]> csv = ImportCaseFiles.generate(fixture, caseName, Format.CSV);
        assertThat(excel.keySet()).containsExactlyElementsOf(csv.keySet());
        for (String fileName : excel.keySet()) {
            JsonNode rowNames = reviewCase.required("files").required(fileName);
            assertRows(fixture, rowNames, new ExcelImportParser().parse(new ByteArrayInputStream(excel.get(fileName))));
            assertRows(fixture, rowNames, new CsvImportParser().parse(new ByteArrayInputStream(csv.get(fileName))));
        }
        for (JsonNode upload : reviewCase.required("uploads")) {
            String fileName = upload.required("file").textValue();
            assertThat(csv).containsKey(fileName);
            assertThat(upload.required("rowActions").size()).isEqualTo(reviewCase.required("files").required(fileName).size());
        }
    }

    // Verifies: [AC-20]
    @Test
    @DisplayName("AC-20 已提交的双格式示例含有出处无标识及同名不同标识的三条招聘发布")
    void checkedInExamplesMatchTheReviewCase() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        JsonNode rowNames = fixture.required("cases").required(fixture.required("exampleCase").textValue())
                .required("files").required("publications");
        try (InputStream excel = ImportParserFixtures.open("review-cases.xlsx");
             InputStream csv = ImportParserFixtures.open("review-cases.csv")) {
            assertRows(fixture, rowNames, new ExcelImportParser().parse(excel));
            assertRows(fixture, rowNames, new CsvImportParser().parse(csv));
        }
        assertThat(ImportCaseFiles.rowFields(fixture, rowNames.get(0).textValue())).containsKey("provenance")
                .doesNotContainKeys("sourcePublicationNumber", "originalUrl");
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, rowNames.get(1).textValue());
        Map<String, String> second = ImportCaseFiles.rowFields(fixture, rowNames.get(2).textValue());
        assertThat(second).containsEntry("companyName", first.get("companyName"))
                .containsEntry("jobTitle", first.get("jobTitle"))
                .doesNotContainEntry("sourcePublicationNumber", first.get("sourcePublicationNumber"))
                .doesNotContainEntry("originalUrl", first.get("originalUrl"));
    }

    // Verifies: [AC-19] [INV-07]
    @ParameterizedTest(name = "AC-19 {0} 原文件重提复用字节，另一文件摘要不同且预期跳过")
    @EnumSource(Format.class)
    void reuploadReusesBytesButAnotherFileHasADistinctDigest(Format format) throws IOException, NoSuchAlgorithmException {
        JsonNode fixture = ImportCaseFiles.load();
        String repeated = "same-successful-file";
        Map<String, byte[]> originals = ImportCaseFiles.generate(fixture, repeated, format);
        JsonNode uploads = fixture.required("cases").required(repeated).required("uploads");
        byte[] original = originals.get(uploads.get(0).required("file").textValue());
        byte[] retried = originals.get(uploads.get(1).required("file").textValue());
        assertThat(original).isNotEmpty().isSameAs(retried);
        assertThat(uploads.get(1).required("originalBatch").booleanValue()).isTrue();

        String different = "same-publication-different-file";
        Map<String, byte[]> differentFiles = ImportCaseFiles.generate(fixture, different, format);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        assertThat(digest.digest(differentFiles.get("new-evidence")))
                .isNotEqualTo(digest.digest(differentFiles.get("original")));
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, "first");
        Map<String, String> newEvidence = ImportCaseFiles.rowFields(fixture, "firstNewEvidence");
        assertThat(newEvidence.remove("obtainedAt")).isNotEqualTo(first.remove("obtainedAt"));
        assertThat(newEvidence.remove("provenance")).isNotEqualTo(first.remove("provenance"));
        assertThat(newEvidence).isEqualTo(first);
        assertThat(fixture.required("cases").required(different).required("uploads").get(1)
                .required("rowActions").get(0).textValue()).isEqualTo("SKIP");
    }

    // Verifies: [AC-21] [AC-22] [AC-26] [INV-07]
    @Test
    @DisplayName("AC-21/22/26 核验生效保留空白输入的旧值，未核验或冲突的正式记录保持原样")
    void formalPublicationExpectationsCoverConfirmedChangesAndAtomicRejection() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        JsonNode cases = fixture.required("cases");
        JsonNode confirmed = cases.required("confirmed-headcount");
        assertThat(ImportCaseFiles.rowFields(fixture, "headcountChange")).doesNotContainKey("education");
        assertThat(confirmed.required("formalAfter").get(0).required("fields").required("education").textValue())
                .isEqualTo("本科");
        assertThat(confirmed.required("formalAfter").get(0).required("fields").required("headcount").textValue())
                .isEqualTo("5");
        JsonNode supplement = cases.required("confirmed-supplement");
        assertThat(supplement.required("formalBefore").get(0).required("fields").required("education").isNull()).isTrue();
        assertThat(supplement.required("formalAfter").get(0).required("fields").required("education").textValue())
                .isEqualTo("本科");
        for (String caseName : new String[]{"unconfirmed-update", "same-batch-content-conflict", "different-publications-for-two-identifiers"}) {
            JsonNode rejected = cases.required(caseName);
            assertThat(rejected.required("formalBefore")).isEqualTo(rejected.required("formalAfter"));
            assertThat(rejected.required("uploads").get(0).required("resultStatus").textValue()).isEqualTo("REJECTED");
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-27] [AC-29]
    @ParameterizedTest(name = "AC-02/27/29 {0} 按源列位置映射到相同招聘发布，空白人数及日期保留未知")
    @ValueSource(strings = {"standard.xlsx", "standard.csv", "aliases.xlsx", "aliases.csv"})
    void mappedFilesMatchEachExpectedColumnAndRow(String file) throws IOException {
        JsonNode fixture = mappingCases();
        JsonNode columns = fixture.required("columns").required(file.substring(0, file.indexOf('.')));
        JsonNode rows = fixture.required("rows");
        List<List<String>> records = readRecords(file);
        assertThat(records).hasSize(rows.size() + 1);
        List<String> headers = records.get(0);
        assertThat(headers).hasSize(columns.size());
        List<String> targets = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            JsonNode column = columns.get(i);
            assertThat(column.required("sourceIndex").intValue()).isEqualTo(i + 1);
            assertThat(headers.get(i)).as("第 %d 列", i + 1).isEqualTo(column.required("sourceName").textValue());
            if (!column.required("targetField").isNull()) {
                targets.add(column.required("targetField").textValue());
            }
        }
        assertThat(targets).doesNotHaveDuplicates();
        JsonNode policy = fixture.required("authorization");
        assertThat(policy.required("canAcquire").booleanValue()).isTrue();
        for (int i = 0; i < rows.size(); i++) {
            JsonNode row = rows.get(i);
            List<String> record = records.get(i + 1);
            assertThat(record).as("%s 第 %d 行", file, i + 2).hasSize(columns.size());
            Map<String, String> mapped = new LinkedHashMap<>();
            for (int c = 0; c < columns.size(); c++) {
                String field = columns.get(c).required("targetField").textValue();
                if (field == null) {
                    assertThat(record.get(c)).isEqualTo(row.required("skipped").path(headers.get(c)).asText(""));
                } else if (!record.get(c).isEmpty()) {
                    mapped.put(field, record.get(c));
                }
            }
            assertThat(row.required("rowNumber").intValue()).isEqualTo(i + 2);
            assertThat(JSON.<JsonNode>valueToTree(mapped)).as("%s 第 %d 行", file, i + 2).isEqualTo(row.required("fields"));
            assertThat(mapped).containsEntry("sourceChannel", policy.required("sourceChannel").textValue());
            OffsetDateTime.parse(mapped.get("obtainedAt"));
            assertThat(mapped.get("provenance")).contains(row.required("sourceTable").textValue() + " 分表 / 原始行 2");
            List<String> missing = new ArrayList<>();
            for (String field : Arrays.asList("workCity", "industryCategory", "skillRequirements", "publishedOn")) {
                if (!mapped.containsKey(field)) {
                    missing.add(field);
                }
            }
            assertThat(JSON.<JsonNode>valueToTree(missing)).as("第 %d 行分析缺项", i + 2).isEqualTo(row.required("missingAnalysisFields"));
        }
    }

    // Implements: [REQ-02] [AC-27] [AC-28] [AC-29]
    @Test
    @DisplayName("AC-27/28/29 重名列可分别选择，分表按已核实的招聘主体映射，区分来源缺映射和缺行值")
    void sourceTablesAndRequiredSourceChannelHaveDistinctExpectations() throws IOException {
        JsonNode fixture = mappingCases();
        JsonNode rows = fixture.required("rows");
        assertThat(rows).hasSize(4);
        JsonNode x = rows.get(0), b = rows.get(1), c = rows.get(2), e = rows.get(3);
        assertThat(x.required("fields").required("region").textValue()).isEqualTo("华东");
        assertThat(x.required("fields").has("workCity")).isFalse();
        assertThat(x.required("fields").has("headcount")).isFalse();
        assertThat(b.required("fields").required("companyName")).isEqualTo(b.required("sourceValues").required("公司名称"));
        assertThat(b.required("recruitingCompanyBasis").textValue()).contains("甲公司");
        assertThat(b.required("skipped").required("证券代码").textValue()).isNotEmpty();
        assertThat(b.required("fields").has("sourcePublicationNumber")).isFalse();
        assertThat(c.required("skipped").required("下属人数").asText()).isEqualTo("8");
        assertThat(c.required("fields").has("headcount")).isFalse();
        assertThat(c.required("recruitingCompanyBasis").textValue()).contains("交付说明");
        assertThat(e.required("fields").required("salary").textValue()).isEqualTo("面议");
        assertThat(e.required("missingAnalysisFields").toString()).isEqualTo("[\"industryCategory\"]");
        assertThat(e.required("resultStatus").textValue()).isEqualTo("COMMITTED");

        JsonNode columns = fixture.required("columns").required("aliases");
        List<String> locations = new ArrayList<>();
        int skipped = 0;
        for (JsonNode column : columns) {
            if ("地点".equals(column.required("sourceName").textValue())) {
                locations.add(column.required("targetField").textValue());
            }
            if (column.required("targetField").isNull()) {
                skipped++;
            }
        }
        assertThat(locations).containsExactly("region", "workCity");
        assertThat(skipped).isGreaterThanOrEqualTo(2);
        for (JsonNode scenario : fixture.required("sourceChannelCases")) {
            JsonNode column = columns.get(scenario.required("sourceIndex").intValue() - 1);
            assertThat(column.required("targetField").textValue()).isEqualTo("sourceChannel");
            assertThat(scenario.required("issue").required("field").textValue()).isEqualTo("sourceChannel");
            assertThat(scenario.required("canSubmit").booleanValue()).isFalse();
        }
        JsonNode cases = fixture.required("sourceChannelCases");
        assertThat(cases).hasSize(2);
        assertThat(cases.get(0).required("targetField").isNull()).isTrue();
        assertThat(cases.get(1).required("value").textValue()).isEmpty();
        assertThat(cases.get(1).required("rowNumber").intValue()).isEqualTo(3);
        assertThat(cases.get(0).required("issue").required("rowNumber").isNull()).isTrue();
        assertThat(cases.get(1).required("issue").required("rowNumber").intValue()).isEqualTo(3);
    }

    private static JsonNode mappingCases() throws IOException {
        try (InputStream input = ImportParserFixtures.open("mapping-cases.json")) {
            return JSON.readTree(input);
        }
    }

    private static List<List<String>> readRecords(String file) throws IOException {
        List<List<String>> records = new ArrayList<>();
        try (InputStream input = ImportParserFixtures.open(file)) {
            if (file.endsWith(".csv")) {
                try (CSVParser csv = CSVFormat.RFC4180.parse(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                    for (CSVRecord record : csv) {
                        records.add(record.toList());
                    }
                }
            } else {
                try (XSSFWorkbook workbook = new XSSFWorkbook(input)) {
                    assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
                    DataFormatter formatter = new DataFormatter(Locale.ROOT);
                    for (Row row : workbook.getSheetAt(0)) {
                        assertThat(row.getRowNum()).isEqualTo(records.size());
                        List<String> values = new ArrayList<>();
                        int width = workbook.getSheetAt(0).getRow(0).getLastCellNum();
                        assertThat((int) row.getLastCellNum()).isLessThanOrEqualTo(width);
                        for (int i = 0; i < width; i++) {
                            values.add(formatter.formatCellValue(row.getCell(i)));
                        }
                        records.add(values);
                    }
                }
            }
        }
        return records;
    }

    private static Stream<Arguments> reviewCases() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        List<Arguments> arguments = new ArrayList<>();
        fixture.required("cases").fields().forEachRemaining(entry -> arguments.add(Arguments.of(
                entry.getValue().required("specIds") + " " + entry.getKey(), fixture, entry.getKey())));
        return arguments.stream();
    }

    private static void assertRows(JsonNode fixture, JsonNode rowNames, List<ImportRow> rows) {
        assertThat(rows).hasSize(rowNames.size());
        ImportRowValidator validator = new ImportRowValidator();
        for (int index = 0; index < rows.size(); index++) {
            ImportRow row = rows.get(index);
            String rowName = rowNames.get(index).textValue();
            assertThat(row.getRowNumber()).as(rowName).isEqualTo(index + 2);
            assertThat(row.getFields()).as(rowName).isEqualTo(ImportCaseFiles.rowFields(fixture, rowName));
            assertThat(validator.validate(row).getIssues()).as(rowName).isEmpty();
        }
    }
}
