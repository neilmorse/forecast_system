package com.yt.data.service;

import com.yt.data.parse.ImportTemplate;
import com.yt.data.parse.ImportTemplateException;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class ColumnSelectionTest {
    private static final List<String> HEADERS = Arrays.asList("地点", "地点", "区域", "岗位编码", "发布编号");

    // Implements: [REQ-02] [AC-27] [AC-28]. Required targets are checked at preview.
    @ParameterizedTest(name = "AC-27/28 {0}")
    @MethodSource("acceptedSelections")
    void preservesEachSourcePositionAndAllowsSkippedTargets(String scenario, Map<Integer, String> selection) {
        assertThat(ImportTemplate.selectedFields(HEADERS, selection)).as(scenario).isEqualTo(selection);
    }

    static Stream<Arguments> acceptedSelections() {
        return Stream.of(
                arguments("两个地点按位置分别选地区、工作城市", targets("region", "workCity", null, null, null)),
                arguments("多个空目标跳过，发布编号仍可同名映射", targets(null, null, null, null, "sourcePublicationNumber")),
                arguments("重复目标修正后只保留第二列", targets(null, "region", null, null, null)));
    }

    // Implements: [REQ-02] [AC-27]. Every conflicting position must appear exactly once.
    @ParameterizedTest(name = "AC-27 {0}")
    @MethodSource("duplicateTargets")
    void reportsEveryConflictingSourceIndexAndField(String scenario, Map<Integer, String> selection, Tuple[] issues) {
        Throwable rejection = catchThrowable(() -> ImportTemplate.selectedFields(HEADERS, selection));
        assertThat(rejection).as("%s，选择 %s 应返回 DUPLICATE_TARGET_MAPPING，冲突列 %s", scenario, selection,
                Arrays.toString(issues)).isNotNull();
        assertThat(rejection).extracting("code").isEqualTo("DUPLICATE_TARGET_MAPPING");
        assertThat(rejection).extracting("issues").asInstanceOf(LIST).extracting("sourceIndex", "field")
                .containsExactlyInAnyOrder(issues);
    }

    static Stream<Arguments> duplicateTargets() {
        return Stream.of(
                arguments("两列选地区", targets("region", "workCity", "region", null, null),
                        new Tuple[]{tuple(1, "region"), tuple(3, "region")}),
                arguments("三列选工作城市", targets("workCity", "workCity", "workCity", null, "sourcePublicationNumber"),
                        new Tuple[]{tuple(1, "workCity"), tuple(2, "workCity"), tuple(3, "workCity")}));
    }

    // Implements: [REQ-02] [AC-27]. A job code alone does not identify a single publication.
    @ParameterizedTest(name = "REQ-02/AC-27 {0}")
    @MethodSource("invalidSelections")
    void rejectsInvalidSourcePositionsUnknownTargetsAndJobCodesWithoutIdentityBasis(
            String scenario, int sourceIndex, String targetField) {
        Map<Integer, String> selection = targets(null, null, null, null, null);
        selection.put(sourceIndex, targetField);
        assertThatThrownBy(() -> ImportTemplate.selectedFields(HEADERS, selection), "%s，选择 %s 应被拒绝", scenario, selection)
                .isInstanceOf(ImportTemplateException.class);
    }

    static Stream<Arguments> invalidSelections() {
        return Stream.of(
                arguments("负数源列位置", -1, "region"),
                arguments("源列位置从 1 开始", 0, "region"),
                arguments("源列位置超出五列表头", 6, "region"),
                arguments("第一个地点选择字典外目标", 1, "unknownTarget"),
                arguments("岗位编码缺少单次招聘发布识别依据", 4, "sourcePublicationNumber"));
    }

    private static Map<Integer, String> targets(String... targetFields) {
        Map<Integer, String> selection = new LinkedHashMap<>();
        for (int i = 0; i < targetFields.length; i++) {
            selection.put(i + 1, targetFields[i]);
        }
        return selection;
    }
}
