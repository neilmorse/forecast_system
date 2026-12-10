package com.yt.data.service;

import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.ImportRow;
import com.yt.data.service.ImportRowValidator.Issue;
import com.yt.data.service.ImportRowValidator.Validation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ImportRowValidatorTest {
    private static final int ROW_NUMBER = 7;
    private static final String ORIGINAL_URL = "https://recruitment.example.test/notices/valid-001";
    private static final String PROVENANCE = "合成招聘公告甲第 1 条";
    private final ImportRowValidator validator = new ImportRowValidator();

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("AC-40 本表来源补空且优先使用逐行值")
    void fillsOnlyMissingSourceValues() {
        Map<String,String> fields = validFields();
        fields.put("provenance", "  ");
        Map<String,String> defaults = new LinkedHashMap<>();
        defaults.put("sourceChannel", "其他来源");
        defaults.put("provenance", "本表出处");
        Validation result = validator.validateMappedRows(fields.keySet(),
                Collections.singletonList(new ImportRow(2, fields).withSourceDefaults(defaults))).get(0);
        assertThat(result.getValidRow().get().getFields()).containsEntry("provenance", "本表出处")
                .containsEntry("sourceChannel", fields.get("sourceChannel"));
    }

    // Implements: [REQ-02] [AC-18]
    @ParameterizedTest(name = "AC-18 {1}必填，缺失和纯空白均可定位")
    @CsvSource({"companyName,企业名称", "jobTitle,岗位名称"})
    void reportsEachRequiredField(String field, String label) {
        Map<String, String> fields = validFields();
        fields.remove(field);
        assertIssue(validator.validate(new ImportRow(ROW_NUMBER, fields)), "INVALID_FIELD",
                Collections.singletonList(field), label + "必填");

        for (String blank : Arrays.asList(" \t ", "\u3000", "\u00a0", "\0")) {
            fields.put(field, blank);
            assertIssue(validator.validate(new ImportRow(ROW_NUMBER, fields)), "INVALID_FIELD",
                    Collections.singletonList(field), label + "必填");
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/AC-18 原始链接与出处可以留空 [{0}, {1}]")
    @MethodSource("provenanceValues")
    void checksTheOriginalUrlAndProvenanceTogether(String originalUrl, String provenance) {
        Map<String, String> fields = validFields();
        fields.put("originalUrl", originalUrl);
        fields.put("provenance", provenance);

        Validation result = validator.validate(new ImportRow(ROW_NUMBER, fields));
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getValidRow()).isPresent();
    }

    static Stream<Arguments> provenanceValues() {
        return Stream.of(
                Arguments.of(ORIGINAL_URL, null),
                Arguments.of(null, PROVENANCE),
                Arguments.of(ORIGINAL_URL, PROVENANCE),
                Arguments.of(null, null),
                Arguments.of(" ", "\t"));
    }

    // Implements: [REQ-02] [AC-02]
    @ParameterizedTest(name = "AC-02 招聘人数 {0} 保持未知或规范为精确的正整数 {1}")
    @MethodSource("validHeadcounts")
    void keepsUnknownOrExactHeadcountAndPreservesUnknownPublicationDate(String input, String expected) {
        Map<String, String> fields = validFields();
        if (input != null) {
            fields.put("headcount", input);
            fields.put("publishedOn", " ");
        }
        ImportRow row = new ImportRow(ROW_NUMBER, fields);

        Validation result = validator.validate(row);

        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getValidRow()).hasValueSatisfying(validated -> {
            assertThat(validated.getRowNumber()).isEqualTo(ROW_NUMBER);
            assertThat(validated.getFields()).doesNotContainKey("publishedOn");
            if (expected == null) {
                assertThat(validated.getFields()).doesNotContainKey("headcount");
            } else {
                assertThat(validated.getFields()).containsEntry("headcount", expected);
            }
        });
        assertThat(row.getFields()).isEqualTo(fields);
    }

    static Stream<Arguments> validHeadcounts() {
        return Stream.of(
                Arguments.of(null, null),
                Arguments.of("", null),
                Arguments.of(" \t ", null),
                Arguments.of("1", "1"),
                Arguments.of(" 00012 ", "12"),
                Arguments.of("900719925474099312345", "900719925474099312345"));
    }

    // Implements: [REQ-02] [AC-18]
    @ParameterizedTest(name = "AC-18 非法招聘人数 {0} 报告字段及原因")
    @ValueSource(strings = {"0", "000", "-1", "1.5", "若干", "2-5"})
    void rejectsZeroNegativeFractionalAndImpreciseHeadcounts(String headcount) {
        Map<String, String> fields = validFields();
        fields.put("headcount", headcount);

        assertIssue(validator.validate(new ImportRow(ROW_NUMBER, fields)), "INVALID_FIELD",
                Collections.singletonList("headcount"), "招聘人数须为正整数或留空");
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/AC-18 {0} 的非空非法日期或时间报告字段及原因")
    @CsvSource(delimiter = '|', value = {
            "obtainedAt|2026-11-26T09:30:00|取得时间须为带偏移的 ISO 8601 时间",
            "obtainedAt|2026-02-29T09:30:00+08:00|取得时间须为带偏移的 ISO 8601 时间",
            "publishedOn|2026-02-29|原始发布日期须为有效的 YYYY-MM-DD 日期",
            "publishedOn|2026/11/25|原始发布日期须为有效的 YYYY-MM-DD 日期"})
    void rejectsMalformedDateAndAcquisitionTime(String field, String value, String reason) {
        Map<String, String> fields = validFields();
        fields.put(field, value);

        assertIssue(validator.validate(new ImportRow(ROW_NUMBER, fields)), "INVALID_FIELD",
                Collections.singletonList(field), reason);
    }

    // Implements: [REQ-02] [AC-18]
    @ParameterizedTest(name = "AC-18 百行 {0} 样本恰有三条带行号、字段和原因的问题")
    @ValueSource(strings = {"csv", "xlsx"})
    void reportsExactlyTheThreeExpectedProblemsFromTheSharedFixture(String extension) throws IOException {
        try (InputStream input = Files.newInputStream(Paths.get("..", "..", "tests", "fixtures", "imports",
                "invalid-100." + extension))) {
            List<ImportRow> rows = "csv".equals(extension)
                    ? new CsvImportParser().parse(input)
                    : new ExcelImportParser().parse(input);
            assertThat(rows).hasSize(100);
            List<Issue> issues = rows.stream().map(validator::validate)
                    .flatMap(validation -> validation.getIssues().stream()).collect(Collectors.toList());

            assertThat(issues).extracting(Issue::getRowNumber, Issue::getCode, Issue::getFields, Issue::getMessage)
                    .containsExactly(
                            tuple(8, "INVALID_FIELD", Collections.singletonList("companyName"), "企业名称必填"),
                            tuple(45, "INVALID_FIELD", Collections.singletonList("headcount"), "招聘人数须为正整数或留空"),
                            tuple(92, "INVALID_FIELD", Collections.singletonList("jobTitle"), "岗位名称必填"));
        }
    }

    private static Map<String, String> validFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("companyName", "合成企业甲");
        fields.put("jobTitle", "数据分析助理");
        fields.put("sourceChannel", "合成招聘公告甲");
        fields.put("obtainedAt", "2026-11-26T09:30:00+08:00");
        fields.put("provenance", PROVENANCE);
        return fields;
    }

    private static void assertIssue(Validation result, String code, List<String> fields, String reason) {
        assertThat(result.getIssues()).extracting(Issue::getRowNumber, Issue::getCode, Issue::getFields, Issue::getMessage)
                .containsExactly(tuple(ROW_NUMBER, code, fields, reason));
        assertThat(result.getValidRow()).isEmpty();
    }
}
