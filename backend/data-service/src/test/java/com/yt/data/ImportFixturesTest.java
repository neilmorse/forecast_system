package com.yt.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

class ImportFixturesTest {
    private static final Path FIXTURES = Paths.get("..", "..", "tests", "fixtures", "imports");
    private static final ObjectMapper JSON = new ObjectMapper();

    // Implements: [AC-02]
    @Test
    @DisplayName("AC-02 两种格式表示相同招聘记录，空白人数及原始发布日期均保留未知")
    void validExcelAndCsvKeepTheSameRecordsAndUnknownValues() throws IOException {
        JsonNode baseline = baseline();
        List<List<String>> rows = matchingRows(baseline, "valid");
        JsonNode expected = baseline.path("fixtures").path("valid");
        assertThat(rows).hasSize(expected.path("recordCount").intValue() + 1);
        JsonNode data = baseline.path("data_db");
        assertThat(strings(data.path("retainFields"))).contains("sourceChannel", "obtainedAt", "provenance");
        assertThat(strings(data.path("displayFields"))).contains("sourceChannel", "obtainedAt", "provenance");
        assertThat(rows.get(1).get(rows.get(0).indexOf("招聘人数"))).isEqualTo("3");
        assertThat(rows.get(1).get(rows.get(0).indexOf("原始发布日期"))).isEqualTo("2026-11-25");
        List<String> unknownFields = strings(expected.path("unknownFields"));
        assertThat(unknownFields).containsExactly("招聘人数", "原始发布日期");
        for (String field : unknownFields) {
            assertThat(rows.get(expected.path("unknownRowNumber").intValue() - 1)
                    .get(rows.get(0).indexOf(field))).as(field).isEmpty();
        }
    }

    // Implements: [AC-18]
    @Test
    @DisplayName("AC-18 一百行中恰有三行分别缺企业名称、人数为非整数、缺原始链接和出处")
    void invalidExcelAndCsvContainExactlyTheThreeSpecifiedRowErrors() throws IOException {
        JsonNode baseline = baseline();
        List<List<String>> rows = matchingRows(baseline, "invalid-100");
        JsonNode expected = baseline.path("fixtures").path("invalid-100");
        assertThat(rows).hasSize(expected.path("recordCount").intValue() + 1);
        List<List<String>> actual = new ArrayList<>();
        for (int index = 1; index < rows.size(); index++) {
            List<String> row = rows.get(index);
            List<String> headers = rows.get(0);
            String rowNumber = Integer.toString(index + 1);
            assertThat(row.get(headers.indexOf("岗位名称"))).as("第 %s 行岗位名称", rowNumber).isNotBlank();
            if (row.get(headers.indexOf("企业名称")).isEmpty()) {
                actual.add(Arrays.asList(rowNumber, "企业名称"));
            }
            String headcount = row.get(headers.indexOf("招聘人数"));
            if (!headcount.isEmpty() && !headcount.matches("[1-9][0-9]*")) {
                actual.add(Arrays.asList(rowNumber, "招聘人数"));
                assertThat(headcount).isEqualTo("1.5");
            }
            if (row.get(headers.indexOf("原始链接")).isEmpty() && row.get(headers.indexOf("出处")).isEmpty()) {
                actual.add(Arrays.asList(rowNumber, "原始链接", "出处"));
            }
        }
        List<List<String>> expectedErrors = new ArrayList<>();
        expected.path("errors").forEach(error -> {
            List<String> entry = new ArrayList<>();
            entry.add(error.path("rowNumber").asText());
            entry.addAll(strings(error.path("fields")));
            assertThat(error.path("reason").asText()).isNotBlank();
            expectedErrors.add(entry);
        });
        assertThat(actual).hasSize(3).containsExactlyElementsOf(expectedErrors);
    }

    // Implements: [AC-25]
    @Test
    @DisplayName("AC-25 合成基线预置错误角色和两组独立的账号、范围与来源渠道")
    void resetBaselineHasWrongRoleAndTwoIndependentAuthorizationScopes() throws IOException {
        JsonNode baseline = baseline();
        JsonNode userScopes = baseline.path("user_db").path("scopes");
        JsonNode dataScopes = baseline.path("data_db").path("scopes");
        JsonNode accounts = baseline.path("user_db").path("accounts");
        assertAll(
                () -> assertThat(userScopes).hasSize(2),
                () -> assertThat(dataScopes).hasSize(2),
                () -> assertThat(accounts).hasSize(3),
                () -> assertThat(baseline.path("reset").path("databases")).hasSize(2));
        for (int index = 0; index < 2; index++) {
            int scopeId = userScopes.get(index).path("id").intValue();
            assertThat(dataScopes.get(index).path("scopeId").intValue()).isEqualTo(scopeId);
            assertThat(dataScopes.get(index).path("canAcquire").booleanValue()).isTrue();
            assertThat(accounts.get(index).path("role").asText()).isEqualTo("数据分析员");
            assertThat(accounts.get(index).path("scopeIds").toString()).isEqualTo("[" + scopeId + "]");
        }
        assertThat(userScopes.get(0).path("id")).isNotEqualTo(userScopes.get(1).path("id"));
        assertThat(dataScopes.get(0).path("sourceId")).isNotEqualTo(dataScopes.get(1).path("sourceId"));
        assertThat(dataScopes.get(0).path("sourceChannel")).isNotEqualTo(dataScopes.get(1).path("sourceChannel"));
        assertThat(accounts.get(2).path("role").asText()).isEqualTo("教师");
        assertThat(accounts.get(2).path("scopeIds")).isEqualTo(accounts.get(0).path("scopeIds"));
    }

    private static JsonNode baseline() throws IOException {
        Path path = FIXTURES.resolve("baseline.json");
        assertThat(path).as("T005 合成基线").isRegularFile();
        return JSON.readTree(path.toFile());
    }

    private static List<List<String>> matchingRows(JsonNode baseline, String fixture) throws IOException {
        List<String> headers = strings(baseline.path("headers"));
        List<List<String>> csvRows = new ArrayList<>();
        try (Reader input = Files.newBufferedReader(FIXTURES.resolve(fixture + ".csv"), StandardCharsets.UTF_8);
             CSVParser csv = CSVFormat.DEFAULT.parse(input)) {
            for (CSVRecord record : csv) {
                assertThat(record.getRecordNumber()).isEqualTo(csvRows.size() + 1L);
                assertThat(record).hasSize(headers.size());
                csvRows.add(record.toList());
            }
        }

        List<List<String>> excelRows = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(FIXTURES.resolve(fixture + ".xlsx").toFile(), null, true)) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            for (Row row : sheet) {
                assertThat(row.getRowNum()).isEqualTo(excelRows.size());
                List<String> values = new ArrayList<>();
                for (int column = 0; column < headers.size(); column++) {
                    values.add(formatter.formatCellValue(row.getCell(column)));
                }
                excelRows.add(values);
            }
        }
        assertThat(csvRows.get(0)).containsExactlyElementsOf(headers);
        assertThat(excelRows).containsExactlyElementsOf(csvRows);
        int scopeId = baseline.path("fixtures").path(fixture).path("scopeId").intValue();
        JsonNode scope = baseline.path("data_db").path("scopes").get(0);
        assertThat(scope.path("scopeId").intValue()).isEqualTo(scopeId);
        for (List<String> row : excelRows.subList(1, excelRows.size())) {
            assertThat(row.get(headers.indexOf("来源渠道"))).isEqualTo(scope.path("sourceChannel").asText());
            OffsetDateTime.parse(row.get(headers.indexOf("取得时间")));
        }
        return excelRows;
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return values;
    }
}
