package com.yt.data.service;

import com.yt.data.parse.ImportRow;
import com.yt.data.service.ImportRowValidator.Issue;
import com.yt.data.service.ImportRowValidator.MissingRequiredMapping;
import com.yt.data.service.ImportRowValidator.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class MappedImportValidationTest {
    private static final List<String> ANALYSIS = Arrays.asList("workCity", "industryCategory", "skillRequirements", "publishedOn");
    private static final Set<String> ALLOWED = new HashSet<>(ANALYSIS);
    private static final int ROW = 3;
    private final ImportRowValidator validator = new ImportRowValidator();

    // Implements: [REQ-02] [AC-18] [AC-28]
    @ParameterizedTest(name = "AC-28 缺少 {0} 映射只定位目标，映射齐备但第 3 行为空则定位行和字段")
    @CsvSource({"companyName,企业名称", "jobTitle,岗位名称", "sourceChannel,来源渠道", "obtainedAt,取得时间"})
    void distinguishesMissingMappingFromMissingValue(String field, String label) {
        Map<String, String> fields = validFields();
        List<String> targets = new ArrayList<>(fields.keySet());
        targets.remove(field);
        fields.remove(field);
        ImportRow row = new ImportRow(ROW, fields);
        assertThatThrownBy(() -> validator.validateMappedRows(targets, Collections.singletonList(row)))
                .isInstanceOfSatisfying(MissingRequiredMapping.class, error -> assertThat(error.issues)
                        .extracting(Issue::getRowNumber, Issue::getCode, Issue::getFields)
                        .containsExactly(tuple(null, "MISSING_REQUIRED_MAPPING", Collections.singletonList(field))));

        targets.add(field);
        fields.put(field, " \t ");
        Validation invalid = validate(targets, fields);
        assertThat(invalid.getValidRow()).isEmpty();
        assertThat(invalid.getIssues()).extracting(Issue::getRowNumber, Issue::getCode, Issue::getFields, Issue::getMessage)
                .containsExactly(tuple(ROW, "INVALID_FIELD", Collections.singletonList(field), label + "必填"));
    }

    // Implements: [AC-02] [AC-18] [AC-28]
    @ParameterizedTest(name = "AC-28 原始链接/出处映射 {0}/{1}，行值 {2}/{3}")
    @CsvSource({"false,false,false,false", "true,false,false,false", "false,true,false,false",
            "true,true,false,false", "true,false,true,false", "false,true,false,true",
            "true,true,true,false", "true,true,false,true", "true,true,true,true"})
    void requiresAtLeastOneProvenanceMappingAndValue(boolean mapUrl, boolean mapProvenance,
                                                     boolean hasUrl, boolean hasProvenance) {
        Map<String, String> fields = validFields();
        fields.remove("provenance");
        List<String> targets = new ArrayList<>(fields.keySet());
        if (mapUrl) targets.add("originalUrl");
        if (mapProvenance) targets.add("provenance");
        if (hasUrl) fields.put("originalUrl", "https://example.test/notice/7");
        if (hasProvenance) fields.put("provenance", "合成交付表第 3 行");

        if (!mapUrl && !mapProvenance) {
            assertThatThrownBy(() -> validate(targets, fields)).isInstanceOfSatisfying(MissingRequiredMapping.class,
                    error -> assertThat(error.issues).extracting(Issue::getRowNumber, Issue::getCode, Issue::getFields)
                            .containsExactly(tuple(null, "MISSING_REQUIRED_MAPPING", Arrays.asList("originalUrl", "provenance"))));
        } else if (!hasUrl && !hasProvenance) {
            Validation invalid = validate(targets, fields);
            assertThat(invalid.getValidRow()).isEmpty();
            assertThat(invalid.getIssues()).extracting(Issue::getRowNumber, Issue::getFields, Issue::getMessage)
                    .containsExactly(tuple(ROW, Arrays.asList("originalUrl", "provenance"), "至少填写原始链接或出处之一"));
        } else {
            assertThat(validate(targets, fields).getValidRow()).isPresent();
        }
    }

    // Implements: [AC-28]. Mapping coverage is checked even in the absence of data rows.
    @Test
    void reportsAllMissingRequiredMappingsBeforeReadingRows() {
        assertThatThrownBy(() -> validator.validateMappedRows(Arrays.asList(null, "jobTitle"), Collections.emptyList()))
                .isInstanceOfSatisfying(MissingRequiredMapping.class, error -> assertThat(error.issues)
                        .extracting(Issue::getFields).containsExactly(Collections.singletonList("companyName"),
                                Collections.singletonList("sourceChannel"), Collections.singletonList("obtainedAt"),
                                Arrays.asList("originalUrl", "provenance")));
    }

    // Implements: [AC-02] [AC-18]
    @ParameterizedTest(name = "AC-02/18 映射后的招聘人数 {0}，合法性 {1}")
    @CsvSource(value = {"'',true,NULL", "'  ',true,NULL", "00012,true,12", "900719925474099312345,true,900719925474099312345",
            "0,false,NULL", "-1,false,NULL", "1.5,false,NULL", "若干,false,NULL", "2-5,false,NULL"}, nullValues = "NULL")
    void validatesExactOrUnknownHeadcount(String value, boolean valid, String expected) {
        Map<String, String> fields = validFields();
        fields.put("headcount", value);
        Validation result = validate(fields.keySet(), fields);
        if (valid) {
            assertThat(result.getValidRow()).hasValueSatisfying(row -> assertThat(row.getFields().get("headcount")).isEqualTo(expected));
            assertThat(result.getIssues()).isEmpty();
        } else {
            assertThat(result.getValidRow()).isEmpty();
            assertThat(result.getIssues()).extracting(Issue::getRowNumber, Issue::getFields, Issue::getMessage)
                    .containsExactly(tuple(ROW, Collections.singletonList("headcount"), "招聘人数须为正整数或留空"));
        }
    }

    // Implements: [AC-02] [AC-27] [AC-29]
    @ParameterizedTest(name = "AC-29 入库有效，仅缺 {0}，保留提交资格")
    @MethodSource("analysisCombinations")
    void onlyActualMissingAnalysisFieldsAreReported(List<String> missing) {
        Map<String, String> fields = validFields();
        List<String> targets = new ArrayList<>(fields.keySet());
        missing.forEach(field -> fields.put(field, "  "));
        Validation result = validate(targets, fields);
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getValidRow()).hasValueSatisfying(row -> {
            assertThat(row.missingAnalysisFields(ALLOWED, ALLOWED)).containsExactlyElementsOf(missing);
            assertThat(row.getFields()).doesNotContainKeys(missing.toArray(new String[0]));
        });
    }

    static Stream<Arguments> analysisCombinations() {
        return IntStream.range(0, 1 << ANALYSIS.size()).mapToObj(mask -> {
            List<String> missing = new ArrayList<>();
            for (int i = 0; i < ANALYSIS.size(); i++) {
                if ((mask & (1 << i)) != 0) missing.add(ANALYSIS.get(i));
            }
            return Arguments.of(missing);
        });
    }

    // Implements: [AC-24] [AC-27] [AC-29]
    @ParameterizedTest(name = "AC-29 华东映射为工作城市保持未知，留存/展示许可 {0}/{1}")
    @CsvSource({"true,true", "true,false", "false,true", "false,false"})
    void broadRegionRemainsUnknownAndOnlyPermittedGapsAreVisible(boolean retainCity, boolean displayCity) {
        Map<String, String> fields = validFields();
        fields.put("workCity", " 华东 ");
        fields.remove("skillRequirements"); // This optional target was never mapped.
        Set<String> retained = new HashSet<>(ANALYSIS);
        Set<String> displayed = new HashSet<>(ANALYSIS);
        displayed.remove("industryCategory"); // Present in input, hidden in the projection.
        if (!retainCity) retained.remove("workCity");
        if (!displayCity) displayed.remove("workCity");
        Validation result = validate(fields.keySet(), fields);
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getValidRow()).hasValueSatisfying(row -> {
            assertThat(row.getFields()).doesNotContainKey("workCity");
            assertThat(row.missingAnalysisFields(retained, displayed)).containsExactlyElementsOf(retainCity && displayCity
                    ? Arrays.asList("workCity", "skillRequirements") : Collections.singletonList("skillRequirements"));
        });
    }

    // Implements: [AC-27] [AC-29]
    @ParameterizedTest(name = "AC-29 {0} 的获准非空差异可核验，缺项不覆盖已有值")
    @ValueSource(strings = {"workCity", "industryCategory"})
    void comparesApprovedAnalysisFieldChanges(String field) {
        String value = validFields().get(field);
        Map<String, String> proposed = Collections.singletonMap(field, value);
        assertThat(PublicationChanges.compare(Collections.emptyMap(), proposed).changes)
                .extracting(change -> change.field, change -> change.proposedValue).containsExactly(tuple(field, value));
        assertThat(PublicationChanges.compare(proposed, Collections.emptyMap()).changes).isEmpty();
    }

    private Validation validate(Collection<String> targets, Map<String, String> fields) {
        return validator.validateMappedRows(targets, Collections.singletonList(new ImportRow(ROW, fields))).get(0);
    }

    private static Map<String, String> validFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("companyName", "合成企业甲");
        fields.put("jobTitle", "采购员");
        fields.put("sourceChannel", "合成招聘公告甲");
        fields.put("obtainedAt", "2026-11-26T09:03:00+08:00");
        fields.put("provenance", "合成交付表第 3 行");
        fields.put("workCity", "宁波市");
        fields.put("industryCategory", "制造业");
        fields.put("skillRequirements", "采购核算");
        fields.put("publishedOn", "2026-11-25");
        return fields;
    }
}
