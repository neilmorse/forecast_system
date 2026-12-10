package com.yt.data.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.util.StreamUtils;

import java.io.ByteArrayInputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.ByteArrayOutputStream;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Row;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class ImportColumnParserTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final JsonNode cases;

    ImportColumnParserTest() throws IOException {
        try (InputStream input = ImportParserFixtures.open("mapping-cases.json")) {
            cases = JSON.readTree(input);
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-27]
    @ParameterizedTest(name = "AC-02/27 {0} 按位置映射后，招聘人数、原始发布日期和出处与同源数据一致")
    @ValueSource(strings = {"standard.xlsx", "standard.csv", "aliases.xlsx", "aliases.csv"})
    void mapsAllFourFilesToTheSameRecruitmentRows(String file) throws IOException {
        JsonNode columns = columns(file);
        Map<Integer, String> selection = new LinkedHashMap<>();
        for (JsonNode column : columns) {
            selection.put(column.required("sourceIndex").intValue(), column.required("targetField").textValue());
        }
        List<ImportRow> actual = parseFile(file, selection);
        JsonNode expected = cases.required("rows");
        assertThat(actual).hasSize(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            ImportRow row = actual.get(i);
            assertThat(row.getRowNumber()).isEqualTo(expected.get(i).required("rowNumber").intValue());
            assertThat(JSON.<JsonNode>valueToTree(row.getFields())).as("%s 第 %d 行", file, row.getRowNumber())
                    .isEqualTo(expected.get(i).required("fields"));
        }
        assertThat(actual.get(3).getFields()).containsEntry("headcount", "900719925474099312345")
                .containsEntry("sourcePublicationNumber", "000000004").containsEntry("publishedOn", "2026-11-25");
    }

    // Implements: [REQ-02] [AC-27]
    @ParameterizedTest(name = "AC-27 {0} 仅选择第 {1} 列映射至 {2}，其余源列跳过")
    @CsvSource({"aliases.xlsx,1,companyName,companyName", "aliases.csv,1,companyName,companyName",
            "aliases.xlsx,9,region,region", "aliases.csv,9,region,region",
            "aliases.xlsx,10,region,workCity", "aliases.csv,10,region,workCity"})
    void selectsTheFirstColumnOrEitherRepeatedHeaderIndependently(String file, int sourceIndex, String field,
                                                                    String expectedValueField) throws IOException {
        List<ImportRow> rows = parseFile(file, Collections.singletonMap(sourceIndex, field));
        Map<Integer, String> expected = new LinkedHashMap<>();
        for (JsonNode row : cases.required("rows")) {
            JsonNode value = row.required("fields").get(expectedValueField);
            if (value != null) {
                expected.put(row.required("rowNumber").intValue(), value.textValue());
            }
        }
        Map<Integer, String> actual = new LinkedHashMap<>();
        for (ImportRow row : rows) {
            if (!row.getFields().isEmpty()) {
                assertThat(row.getFields()).containsOnlyKeys(field);
                assertThat(actual.put(row.getRowNumber(), row.getFields().get(field))).isNull();
            }
        }
        assertThat(actual).containsExactlyEntriesOf(expected);
    }

    // Implements: [REQ-02] [AC-02] [AC-27]
    @ParameterizedTest(name = "AC-02/27 {0} 引号内换行保留在第 5 行出处，下一条招聘发布在第 6 行")
    @ValueSource(strings = {"standard.csv", "aliases.csv"})
    void quotedProvenanceKeepsTheNextLogicalRowNumber(String file) throws IOException {
        String csv;
        try (InputStream input = ImportParserFixtures.open(file)) {
            csv = StreamUtils.copyToString(input, StandardCharsets.UTF_8);
        }
        // T112 ends with a multiline record. Append the first data record to check the next row number.
        String firstDataRecord = csv.split("\\r?\\n", 3)[1];
        String extended = csv + (csv.endsWith("\n") ? "" : "\n") + firstDataRecord + "\n";
        try (InputStream input = new ByteArrayInputStream(extended.getBytes(StandardCharsets.UTF_8))) {
            List<ImportRow> rows = parse(file, input, Collections.singletonMap(6, "provenance"));
            assertThat(rows).extracting(ImportRow::getRowNumber).containsExactly(2, 3, 4, 5, 6);
            JsonNode expected = cases.required("rows");
            assertThat(rows.get(3).getFields()).containsEntry("provenance",
                    expected.get(3).required("fields").required("provenance").textValue());
            assertThat(rows.get(4).getFields()).isEqualTo(Collections.singletonMap("provenance",
                    expected.get(0).required("fields").required("provenance").textValue()));
        }
    }

    @ParameterizedTest(name = "AC-27/29 {0} 自动映射正文列，任职要求排除联系方式并保留空行的原表位置")
    @ValueSource(strings = {"csv", "xlsx"})
    void readsJobTextUsingPrefilledAliases(String format) throws IOException {
        String[][] cells = {
                {"岗位名称", "岗位职责", "任职要求"},
                {"值班员", "巡查设备", "掌握设备检修；上班地址：测试地点"},
                {"引导员", "", "联系电话：13800000001"}
        };
        Function<List<String>, Map<Integer, String>> select = headers -> {
            Map<Integer, String> targets = new LinkedHashMap<>();
            ImportTemplate.prefill(headers).forEach(c -> targets.put(c.sourceIndex, c.targetField));
            return targets;
        };
        List<ImportRow> rows;
        if ("csv".equals(format)) {
            StringBuilder csv = new StringBuilder();
            for (String[] line : cells) csv.append(String.join(",", line)).append('\n');
            rows = new CsvImportParser().parse(new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)), 10, select);
        } else {
            try (XSSFWorkbook book = new XSSFWorkbook();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                Sheet sheet = book.createSheet();
                for (int i = 0; i < cells.length; i++) {
                    Row row = sheet.createRow(i);
                    for (int j = 0; j < cells[i].length; j++) row.createCell(j).setCellValue(cells[i][j]);
                }
                book.write(bytes);
                rows = new ExcelImportParser().parse(new ByteArrayInputStream(bytes.toByteArray()), 10, select);
            }
        }
        assertThat(rows).extracting(ImportRow::getRowNumber).containsExactly(2, 3);
        assertThat(rows.get(0).getFields()).containsEntry("descriptionExcerpt", "巡查设备")
                .containsEntry("skillRequirements", "掌握设备检修；");
        assertThat(rows.get(1).getFields()).containsOnlyKeys("jobTitle");
    }

    private JsonNode columns(String file) {
        return cases.required("columns").required(file.substring(0, file.indexOf('.')));
    }

    private List<ImportRow> parseFile(String file, Map<Integer, String> selection) throws IOException {
        try (InputStream input = ImportParserFixtures.open(file)) {
            return parse(file, input, selection);
        }
    }

    private List<ImportRow> parse(String file, InputStream input, Map<Integer, String> selection) throws IOException {
        List<String> expectedHeaders = new ArrayList<>();
        columns(file).forEach(column -> expectedHeaders.add(column.required("sourceName").textValue()));
        Function<List<String>, Map<Integer, String>> selectColumns = headers -> {
            assertThat(headers).as("%s 的原始表头和顺序", file).containsExactlyElementsOf(expectedHeaders);
            return selection;
        };
        try {
            return file.endsWith(".xlsx") ? new ExcelImportParser().parse(input, 10, selectColumns)
                    : new CsvImportParser().parse(input, 10, selectColumns);
        } catch (ImportTemplateException failure) {
            throw new AssertionError(file + " 按源列位置 " + selection.keySet() + " 应能读取，在第 "
                    + failure.getRowNumber() + " 行被拒绝：" + failure.getMessage(), failure);
        }
    }
}
