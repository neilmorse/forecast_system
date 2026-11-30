package com.yt.data.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.util.StreamUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import static com.yt.data.parse.ImportParserFixtures.OFFSET_OBTAINED_AT;
import static com.yt.data.parse.ImportParserFixtures.PRECISE_HEADCOUNT;
import static com.yt.data.parse.ImportParserFixtures.TEXT_PUBLICATION_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class CsvImportParserTest {
    private final CsvImportParser parser = new CsvImportParser();
    private final ExcelImportParser excel = new ExcelImportParser();

    // Implements: [REQ-02] [AC-02]
    @Test
    @DisplayName("AC-02 同一组 UTF-8 CSV 和 Excel 招聘数据一致，引号内换行仍是同一逻辑行")
    void preservesUtf8FieldsAndQuotedLineBreaksAtTheSameLogicalRows() throws IOException {
        try (InputStream csv = ImportParserFixtures.open("valid.csv");
             InputStream workbook = ImportParserFixtures.open("valid.xlsx")) {
            List<ImportRow> expected = excel.parse(workbook);
            List<ImportRow> actual = assertDoesNotThrow(() -> parser.parse(csv));
            assertThat(actual).extracting(ImportRow::getRowNumber).containsExactly(2, 3);
            assertThat(actual.get(1).getFields()).containsEntry("companyName", "合成企业乙")
                    .containsEntry("jobDescription", "整理来源证据。\n核对取得时间。")
                    .doesNotContainKeys("publishedOn", "headcount");
            assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
        }
    }

    // Implements: [REQ-02] [AC-02]
    @Test
    @DisplayName("AC-02 CSV 精确长人数、文本发布编号、带偏移时间和空白日期与 Excel 一致")
    void preservesTheExactHeadcountAndUnknownDateInBothFormats() throws IOException {
        String preciseCsv = validCsv()
                .replace("2026-11-26T09:30:00+08:00,https://recruitment.example.test/notices/valid-001",
                        OFFSET_OBTAINED_AT + ",https://recruitment.example.test/notices/valid-001")
                .replace("VALID-001", TEXT_PUBLICATION_NUMBER)
                .replace(",3,统计分析,", "," + PRECISE_HEADCOUNT + ",统计分析,");
        try (InputStream csv = utf8(preciseCsv); InputStream workbook = ImportParserFixtures.preciseWorkbook()) {
            List<ImportRow> expected = excel.parse(workbook);
            List<ImportRow> actual = assertDoesNotThrow(() -> parser.parse(csv));
            assertThat(actual).hasSize(2);
            assertThat(actual.get(0).getFields()).containsEntry("headcount", PRECISE_HEADCOUNT)
                    .containsEntry("obtainedAt", OFFSET_OBTAINED_AT)
                    .containsEntry("sourcePublicationNumber", TEXT_PUBLICATION_NUMBER);
            assertThat(actual.get(1).getFields()).doesNotContainKey("publishedOn");
            assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
        }
    }

    // Implements: [REQ-02] [AC-18]
    @Test
    @DisplayName("AC-18 100 行 CSV 的三处待校验输入仍能按与 Excel 一致的逻辑行号定位")
    void preservesTheThreeInvalidRowsAtTheSamePositionsAsExcel() throws IOException {
        try (InputStream csv = ImportParserFixtures.open("invalid-100.csv");
             InputStream workbook = ImportParserFixtures.open("invalid-100.xlsx")) {
            List<ImportRow> expected = excel.parse(workbook);
            List<ImportRow> actual = assertDoesNotThrow(() -> parser.parse(csv));
            assertThat(actual).hasSize(100);
            assertThat(actual.get(6).getRowNumber()).isEqualTo(8);
            assertThat(actual.get(43).getRowNumber()).isEqualTo(45);
            assertThat(actual.get(90).getRowNumber()).isEqualTo(92);
            assertThat(actual).usingRecursiveComparison().isEqualTo(expected);
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/AC-18 CSV 表头第 1 行 {0}")
    @MethodSource("missingHeaders")
    void reportsMissingHeadersAsTemplateErrors(String scenario, String csv) throws IOException {
        try (InputStream input = utf8(csv)) {
            assertThatThrownBy(() -> parser.parse(input)).isInstanceOfSatisfying(ImportTemplateException.class,
                    error -> {
                        assertThat(error.getRowNumber()).isEqualTo(1);
                        assertThat(error).hasMessageContaining("表头");
                    });
        }
    }

    private static Stream<Arguments> missingHeaders() throws IOException {
        String valid = validCsv();
        return Stream.of(
                Arguments.of("空文件", ""),
                Arguments.of("数据行替代表头", valid.substring(valid.indexOf('\n') + 1)),
                Arguments.of("缺少企业名称列", valid.replace("企业名称,岗位名称", ",岗位名称")));
    }

    private static String validCsv() throws IOException {
        try (InputStream csv = ImportParserFixtures.open("valid.csv")) {
            return StreamUtils.copyToString(csv, StandardCharsets.UTF_8);
        }
    }

    private static InputStream utf8(String csv) {
        return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
    }
}
