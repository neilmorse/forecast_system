package com.yt.data.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImportTemplateMappingTest {
    // Implements: [REQ-02] [AC-27]
    @Test
    @DisplayName("AC-27 同名预填、异名人工修正和未匹配均保留原始列名与位置")
    void preservesTheMatchMethodAndPositionOfEachSourceColumn() {
        List<ImportTemplate.ColumnMapping> columns = ImportTemplate.prefill(
                Arrays.asList("岗位名称", "招聘职位", "地点", "地点", "工作城市", "行业分类", "岗位描述"));
        assertThat(columns).extracting(c -> c.sourceIndex).containsExactly(1, 2, 3, 4, 5, 6, 7);
        assertThat(columns).extracting(c -> c.targetField).containsExactly(
                "jobTitle", null, null, null, "workCity", "industryCategory", "descriptionExcerpt");
        assertThat(columns).extracting(c -> c.matchMethod.name()).containsExactly(
                "SAME_NAME", "UNMATCHED", "UNMATCHED", "UNMATCHED", "SAME_NAME", "SAME_NAME", "SAME_NAME");

        ImportTemplate.ColumnMapping manual = columns.get(1).select("jobTitle");
        assertThat(manual.sourceIndex).isEqualTo(2);
        assertThat(manual.sourceName).isEqualTo("招聘职位");
        assertThat(manual.targetField).isEqualTo("jobTitle");
        assertThat(manual.matchMethod.name()).isEqualTo("MANUAL");
        assertThat(columns.get(0).select("jobTitle").matchMethod.name()).isEqualTo("SAME_NAME");
        assertThat(manual.select(null).matchMethod.name()).isEqualTo("UNMATCHED");
    }
}
