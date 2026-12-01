package com.yt.data.parse;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.service.ImportRowValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ImportCaseFilesTest {
    // Verifies: [AC-19] [AC-20] [AC-21] [AC-22] [AC-26]
    @ParameterizedTest(name = "{0} Excel 与 CSV 的逻辑行和预期行决策可逐案核对")
    @MethodSource("reviewCases")
    void eachReviewCaseHasEquivalentUploadFiles(String description, JsonNode fixture, String caseName) throws IOException {
        JsonNode reviewCase = fixture.required("cases").required(caseName);
        Map<String, byte[]> excel = ImportCaseFiles.generate(fixture, caseName, Format.XLSX);
        Map<String, byte[]> csv = ImportCaseFiles.generate(fixture, caseName, Format.CSV);
        assertThat(excel.keySet()).containsExactlyElementsOf(csv.keySet());
        for (String fileName : excel.keySet()) {
            JsonNode rowNames = reviewCase.required("files").required(fileName);
            assertRows(fixture, rowNames, new ExcelImportParser().parse(new ByteArrayInputStream(excel.get(fileName))));
            assertRows(fixture, rowNames, new CsvImportParser().parse(new ByteArrayInputStream(csv.get(fileName))));
        }
        for (JsonNode upload : reviewCase.required("uploads")) {
            String fileName = upload.required("file").textValue();
            assertThat(csv).containsKey(fileName);
            assertThat(upload.required("rowActions").size()).isEqualTo(reviewCase.required("files").required(fileName).size());
        }
    }

    // Verifies: [AC-20]
    @Test
    @DisplayName("AC-20 已提交的双格式示例含有出处无标识及同名不同标识的三条招聘发布")
    void checkedInExamplesMatchTheReviewCase() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        JsonNode rowNames = fixture.required("cases").required(fixture.required("exampleCase").textValue())
                .required("files").required("publications");
        try (InputStream excel = ImportParserFixtures.open("review-cases.xlsx");
             InputStream csv = ImportParserFixtures.open("review-cases.csv")) {
            assertRows(fixture, rowNames, new ExcelImportParser().parse(excel));
            assertRows(fixture, rowNames, new CsvImportParser().parse(csv));
        }
        assertThat(ImportCaseFiles.rowFields(fixture, rowNames.get(0).textValue())).containsKey("provenance")
                .doesNotContainKeys("sourcePublicationNumber", "originalUrl");
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, rowNames.get(1).textValue());
        Map<String, String> second = ImportCaseFiles.rowFields(fixture, rowNames.get(2).textValue());
        assertThat(second).containsEntry("companyName", first.get("companyName"))
                .containsEntry("jobTitle", first.get("jobTitle"))
                .doesNotContainEntry("sourcePublicationNumber", first.get("sourcePublicationNumber"))
                .doesNotContainEntry("originalUrl", first.get("originalUrl"));
    }

    // Verifies: [AC-19] [INV-07]
    @ParameterizedTest(name = "AC-19 {0} 原文件重提复用字节，另一文件摘要不同且预期跳过")
    @EnumSource(Format.class)
    void reuploadReusesBytesButAnotherFileHasADistinctDigest(Format format) throws IOException, NoSuchAlgorithmException {
        JsonNode fixture = ImportCaseFiles.load();
        String repeated = "same-successful-file";
        Map<String, byte[]> originals = ImportCaseFiles.generate(fixture, repeated, format);
        JsonNode uploads = fixture.required("cases").required(repeated).required("uploads");
        byte[] original = originals.get(uploads.get(0).required("file").textValue());
        byte[] retried = originals.get(uploads.get(1).required("file").textValue());
        assertThat(original).isNotEmpty().isSameAs(retried);
        assertThat(uploads.get(1).required("originalBatch").booleanValue()).isTrue();

        String different = "same-publication-different-file";
        Map<String, byte[]> differentFiles = ImportCaseFiles.generate(fixture, different, format);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        assertThat(digest.digest(differentFiles.get("new-evidence")))
                .isNotEqualTo(digest.digest(differentFiles.get("original")));
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, "first");
        Map<String, String> newEvidence = ImportCaseFiles.rowFields(fixture, "firstNewEvidence");
        assertThat(newEvidence.remove("obtainedAt")).isNotEqualTo(first.remove("obtainedAt"));
        assertThat(newEvidence.remove("provenance")).isNotEqualTo(first.remove("provenance"));
        assertThat(newEvidence).isEqualTo(first);
        assertThat(fixture.required("cases").required(different).required("uploads").get(1)
                .required("rowActions").get(0).textValue()).isEqualTo("SKIP");
    }

    // Verifies: [AC-21] [AC-22] [AC-26] [INV-07]
    @Test
    @DisplayName("AC-21/22/26 核验生效保留空白输入的旧值，未核验或冲突的正式记录保持原样")
    void formalPublicationExpectationsCoverConfirmedChangesAndAtomicRejection() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        JsonNode cases = fixture.required("cases");
        JsonNode confirmed = cases.required("confirmed-headcount");
        assertThat(ImportCaseFiles.rowFields(fixture, "headcountChange")).doesNotContainKey("education");
        assertThat(confirmed.required("formalAfter").get(0).required("fields").required("education").textValue())
                .isEqualTo("本科");
        assertThat(confirmed.required("formalAfter").get(0).required("fields").required("headcount").textValue())
                .isEqualTo("5");
        JsonNode supplement = cases.required("confirmed-supplement");
        assertThat(supplement.required("formalBefore").get(0).required("fields").required("education").isNull()).isTrue();
        assertThat(supplement.required("formalAfter").get(0).required("fields").required("education").textValue())
                .isEqualTo("本科");
        for (String caseName : new String[]{"unconfirmed-update", "same-batch-content-conflict", "different-publications-for-two-identifiers"}) {
            JsonNode rejected = cases.required(caseName);
            assertThat(rejected.required("formalBefore")).isEqualTo(rejected.required("formalAfter"));
            assertThat(rejected.required("uploads").get(0).required("resultStatus").textValue()).isEqualTo("REJECTED");
        }
    }

    private static Stream<Arguments> reviewCases() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        List<Arguments> arguments = new ArrayList<>();
        fixture.required("cases").fields().forEachRemaining(entry -> arguments.add(Arguments.of(
                entry.getValue().required("specIds") + " " + entry.getKey(), fixture, entry.getKey())));
        return arguments.stream();
    }

    private static void assertRows(JsonNode fixture, JsonNode rowNames, List<ImportRow> rows) {
        assertThat(rows).hasSize(rowNames.size());
        ImportRowValidator validator = new ImportRowValidator();
        for (int index = 0; index < rows.size(); index++) {
            ImportRow row = rows.get(index);
            String rowName = rowNames.get(index).textValue();
            assertThat(row.getRowNumber()).as(rowName).isEqualTo(index + 2);
            assertThat(row.getFields()).as(rowName).isEqualTo(ImportCaseFiles.rowFields(fixture, rowName));
            assertThat(validator.validate(row).getIssues()).as(rowName).isEmpty();
        }
    }
}
