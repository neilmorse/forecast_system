package com.yt.data.parse;

import com.yt.data.service.ColumnSelection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

class ColumnSelectionIdentityBasisTest {
    private static final String PUBLICATION = "sourcePublicationNumber";
    private static final String BASIS = "合成授权交付表第 7 列的字段说明：每次招聘发布分配独立且不复用的编号";

    // Implements: [REQ-02] [AC-27]
    @ParameterizedTest(name = "REQ-02 {0} 有单次发布识别依据的岗位编码可读为发布编号")
    @ValueSource(strings = {"CSV", "XLSX"})
    void readsTheJobCodeWithItsOwnIdentityBasis(String format) throws IOException {
        List<ColumnSelection> choices = Collections.singletonList(new ColumnSelection(7, PUBLICATION, BASIS));
        List<ImportRow> rows;
        if ("XLSX".equals(format)) {
            try (InputStream input = ImportParserFixtures.editValidWorkbook(sheet -> {
                sheet.getRow(0).getCell(6).setCellValue("岗位编码");
                sheet.getRow(1).getCell(6).setCellValue("00007");
            })) {
                rows = new ExcelImportParser().parse(input, 100, choices);
            }
        } else {
            byte[] csv = "甲,乙,丙,丁,戊,己,岗位编码\n,,,,,,00007\n".getBytes(StandardCharsets.UTF_8);
            rows = new CsvImportParser().parse(new ByteArrayInputStream(csv), 100, choices);
        }
        assertThat(rows.get(0).getFields()).isEqualTo(Collections.singletonMap(PUBLICATION, "00007"));
    }

    // Implements: [REQ-02] [AC-27]
    @ParameterizedTest(name = "REQ-02 岗位编码须有本列的识别依据 [{0}]")
    @ValueSource(strings = {"", "  ", "　"})
    void anotherColumnsBasisCannotJustifyAJobCode(String blank) {
        List<ColumnSelection> choices = Arrays.asList(new ColumnSelection(1, null, BASIS),
                new ColumnSelection(2, PUBLICATION, blank));
        assertThatThrownBy(() -> ColumnSelection.selectedFields(Arrays.asList("发布编号", "岗位编码"), choices))
                .isInstanceOf(ImportTemplateException.class).hasMessageContaining("第 2 列");
    }

    // Implements: [REQ-02] [AC-27]
    @Test
    void reportsAllConflictsAcrossTwoTargets() {
        List<ColumnSelection> choices = Arrays.asList(new ColumnSelection(3, "region", null),
                new ColumnSelection(1, "region", null), new ColumnSelection(2, "workCity", null),
                new ColumnSelection(4, "workCity", null));
        assertThatThrownBy(() -> ColumnSelection.selectedFields(Arrays.asList("地点", "地点", "地区", "城市"), choices))
                .isInstanceOfSatisfying(ColumnSelection.DuplicateTargetMapping.class, error ->
                        assertThat(error.issues).extracting(i -> i.sourceIndex, i -> i.field)
                                .containsExactlyInAnyOrder(tuple(1, "region"), tuple(2, "workCity"),
                                        tuple(3, "region"), tuple(4, "workCity")));
    }

    // Implements: [REQ-02] [AC-27]
    @Test
    void refusesTwoChoicesForOneSourcePosition() {
        List<ColumnSelection> choices = Arrays.asList(new ColumnSelection(1, null, null),
                new ColumnSelection(1, "region", null));
        assertThatThrownBy(() -> ColumnSelection.selectedFields(Collections.singletonList("地点"), choices))
                .isInstanceOf(ImportTemplateException.class).hasMessageContaining("第 1 列");
    }
}
