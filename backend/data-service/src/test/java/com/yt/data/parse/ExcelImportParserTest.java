package com.yt.data.parse;

import org.apache.poi.common.usermodel.HyperlinkType;
import org.apache.poi.ss.usermodel.Hyperlink;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static com.yt.data.parse.ImportParserFixtures.OFFSET_OBTAINED_AT;
import static com.yt.data.parse.ImportParserFixtures.PRECISE_HEADCOUNT;
import static com.yt.data.parse.ImportParserFixtures.TEXT_PUBLICATION_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExcelImportParserTest {
    private final ExcelImportParser parser = new ExcelImportParser();

    // Implements: [REQ-02] [AC-02]
    @Test
    @DisplayName("AC-02 统一 Excel 表头占第 1 行，发布来源可核对，空白人数和日期保留未知")
    void readsTheSharedTemplateAndPreservesUnknownValues() throws IOException {
        try (InputStream input = ImportParserFixtures.open("valid.xlsx")) {
            List<ImportRow> rows = parser.parse(input);
            assertThat(rows).extracting(ImportRow::getRowNumber).containsExactly(2, 3);
            assertThat(rows.get(0).getFields())
                    .containsEntry("sourceChannel", "合成招聘公告甲")
                    .containsEntry("obtainedAt", "2026-11-26T09:30:00+08:00")
                    .containsEntry("provenance", "合成招聘公告甲第 1 条")
                    .containsEntry("headcount", "3");
            assertThat(rows.get(1).getFields()).doesNotContainKeys("headcount", "publishedOn")
                    .containsEntry("jobDescription", "整理来源证据。\n核对取得时间。");
        }
    }

    // Implements: [REQ-02] [AC-02]
    @Test
    @DisplayName("AC-02 Excel 日期规范为 ISO 日期，带偏移取得时间、文本发布编号和精确长人数保持原值")
    void readsCalendarDatesAndPreservesExactTextValues() throws IOException {
        try (InputStream input = ImportParserFixtures.preciseWorkbook()) {
            List<ImportRow> rows = parser.parse(input);
            assertThat(rows).hasSize(2);
            assertThat(rows.get(0).getFields()).containsEntry("publishedOn", "2026-11-25")
                    .containsEntry("obtainedAt", OFFSET_OBTAINED_AT)
                    .containsEntry("sourcePublicationNumber", TEXT_PUBLICATION_NUMBER)
                    .containsEntry("headcount", PRECISE_HEADCOUNT);
        }
    }

    // Implements: [REQ-02] [AC-18]
    @Test
    @DisplayName("AC-18 100 行样本的三种可定位错误在解析后仍保留原逻辑行号和输入")
    void preservesTheInputAndRowNumbersForTheThreeInvalidRows() throws IOException {
        try (InputStream input = ImportParserFixtures.open("invalid-100.xlsx")) {
            List<ImportRow> rows = parser.parse(input);
            assertThat(rows).hasSize(100);
            assertThat(rows.get(6).getRowNumber()).isEqualTo(8);
            assertThat(rows.get(6).getFields()).doesNotContainKey("companyName");
            assertThat(rows.get(43).getRowNumber()).isEqualTo(45);
            assertThat(rows.get(43).getFields()).containsEntry("headcount", "1.5");
            assertThat(rows.get(90).getRowNumber()).isEqualTo(92);
            assertThat(rows.get(90).getFields()).doesNotContainKeys("originalUrl", "provenance");
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/AC-18 第 1 行表头错误 {0}")
    @MethodSource("invalidHeaders")
    void reportsAnInvalidTemplateAtTheFirstRow(String scenario, Consumer<XSSFSheet> edit, String reason)
            throws IOException {
        try (InputStream input = ImportParserFixtures.editValidWorkbook(edit)) {
            assertThatThrownBy(() -> parser.parse(input)).isInstanceOfSatisfying(ImportTemplateException.class,
                    error -> {
                        assertThat(error.getRowNumber()).isEqualTo(1);
                        assertThat(error).hasMessageContaining(reason);
                    });
        }
    }

    private static Stream<Arguments> invalidHeaders() {
        return Stream.of(
                headerCase("首行缺失", sheet -> sheet.removeRow(sheet.getRow(0)), "缺少表头"),
                headerCase("缺列", sheet -> sheet.getRow(0).removeCell(sheet.getRow(0).getCell(0)), "企业名称"),
                headerCase("重名", sheet -> sheet.getRow(0).getCell(1).setCellValue("企业名称"), "重复"),
                headerCase("额外列", sheet -> sheet.getRow(0).createCell(17).setCellValue("额外列"), "未知模板字段"));
    }

    private static Arguments headerCase(String scenario, Consumer<XSSFSheet> edit, String reason) {
        return Arguments.of(scenario, edit, reason);
    }

    // Implements: [REQ-02] [AC-02]
    @Test
    @DisplayName("AC-02 公式与外部链接只按静态输入读取")
    void treatsTheFormulaAndExternalHyperlinkAsStaticInput() throws IOException {
        String formula = "HYPERLINK(\"https://recruitment.example.test/formula\",\"公式文本\")";
        try (InputStream input = ImportParserFixtures.editValidWorkbook(sheet -> {
            XSSFCell skill = sheet.getRow(1).getCell(14);
            skill.setCellFormula(formula);
            skill.setCellValue("缓存内容");
            XSSFCell originalUrl = sheet.getRow(1).getCell(4);
            Hyperlink link = sheet.getWorkbook().getCreationHelper().createHyperlink(HyperlinkType.URL);
            link.setAddress("https://recruitment.example.test/relationship");
            originalUrl.setHyperlink(link);
        })) {
            List<ImportRow> rows = parser.parse(input);
            assertThat(rows).hasSize(2);
            assertThat(rows.get(0).getFields()).containsEntry("skillRequirements", "=" + formula)
                    .containsEntry("originalUrl", "https://recruitment.example.test/notices/valid-001");
        }
    }

    // Implements: [REQ-02] [AC-18]
    @Test
    @DisplayName("AC-18 读取故障与模板内容错误使用不同失败路径")
    void propagatesAnInputFailureWithItsOriginalCause() {
        IOException failure = new IOException("合成读取故障");
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw failure;
            }
        };
        assertThatThrownBy(() -> parser.parse(broken)).isSameAs(failure);
    }
}
