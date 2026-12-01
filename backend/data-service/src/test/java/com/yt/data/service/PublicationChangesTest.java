package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.parse.ImportCaseFiles;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class PublicationChangesTest {
    // Verifies: [AC-19] [AC-21] [AC-22] [INV-07].
    @ParameterizedTest(name = "{0}")
    @MethodSource("publicationFields")
    void comparesOnlyApprovedNonBlankBusinessFields(String description, Map<String, String> current,
                                                   Map<String, String> proposed, String action, Object[][] differences) {
        PublicationChanges result = PublicationChanges.compare(current, proposed);

        assertThat(result.action()).isEqualTo(action);
        assertThat(result.changes).extracting(change -> change.field, change -> change.previousValue, change -> change.proposedValue)
                .containsExactly(Arrays.stream(differences).map(values -> tuple(values)).toArray(org.assertj.core.groups.Tuple[]::new));
    }

    private static Stream<Arguments> publicationFields() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, "first");
        Map<String, String> headcountChange = ImportCaseFiles.rowFields(fixture, "headcountChange");
        headcountChange.put("education", " \t");
        return Stream.of(
                Arguments.of("[AC-21] 人数 3→5 产生差异，留空学历保留旧值",
                        first, headcountChange, "UPDATE", new Object[][]{{"headcount", "3", "5"}}),
                Arguments.of("[AC-21][AC-22] 原学历未知、新学历有值也生成待核验差异",
                        ImportCaseFiles.rowFields(fixture, "educationMissing"), ImportCaseFiles.rowFields(fixture, "educationSupplemented"),
                        "UPDATE", new Object[][]{{"education", null, "本科"}}),
                Arguments.of("[AC-19] 相同非空业务内容为跳过",
                        first, first, "SKIP", new Object[0][]),
                Arguments.of("[AC-19] 取得时间和出处变化不改变业务内容",
                        first, ImportCaseFiles.rowFields(fixture, "firstNewEvidence"), "SKIP", new Object[0][]),
                Arguments.of("[AC-19][AC-21][INV-01] 仅判断获准的业务字段并保留人数精度",
                        Collections.singletonMap("headcount", "900719925474099312341"),
                        Collections.singletonMap("headcount", "900719925474099312345"),
                        "UPDATE", new Object[][]{{"headcount", "900719925474099312341", "900719925474099312345"}}));
    }
}
