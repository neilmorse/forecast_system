package com.yt.data.service;

import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.parse.ImportRow;
import com.yt.data.service.PublicationConflict.Entry;
import com.yt.data.service.PublicationConflict.Group;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class PublicationConflictTest {
    private final PublicationConflict conflict = new PublicationConflict();

    // Verifies: [AC-26] [INV-07]
    @ParameterizedTest(name = "AC-26 {0} 的两行人数 3 和 5 均定位到招聘人数")
    @CsvSource({"同来源编号,202,N1,,202,N1,", "跨来源链接,201,,https://example.test/A,202,,https://example.test/A"})
    void differingHeadcountRejectsBothRows(String identifier, long source1, String number1, String url1,
                                            long source2, String number2, String url2) {
        List<Group> groups = conflict.group(Arrays.asList(entry(2, source1, number1, url1, "3"),
                entry(3, source2, number2, url2, "5")));

        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).issues).extracting(issue -> issue.rowNumber, issue -> issue.field, issue -> issue.code)
                .containsExactly(tuple(2, "headcount", "DUPLICATE_CONTENT_CONFLICT"),
                        tuple(3, "headcount", "DUPLICATE_CONTENT_CONFLICT"));
    }

    // Verifies: [AC-19] [AC-26] [INV-03] [INV-07], plan B3.
    @Test
    @DisplayName("AC-19/26 两个可靠标识指向不同已有发布，分别定位并提示核对源文件")
    void separateIdentifierOwnersAreReportedWithoutChoosingAnOwner() {
        Evidence number = evidence(42L, "N1", null);
        Evidence url = evidence(43L, null, "https://example.test/A");
        Entry entry = entry(2, 201, "N1", "https://example.test/A", "3", number, url);

        Group group = conflict.group(Collections.singletonList(entry)).get(0);

        assertThat(group.publicationId).isEmpty();
        assertThat(group.issues).extracting(issue -> issue.rowNumber, issue -> issue.field)
                .containsExactly(tuple(2, "sourcePublicationNumber"), tuple(2, "originalUrl"));
        assertThat(group.issues).allSatisfy(issue -> assertThat(issue.message).contains("核对源文件"));
        assertThat(entry.match.getSourcePublicationNumberMatches()).containsExactly(42L);
        assertThat(entry.match.getOriginalUrlMatches()).containsExactly(43L);
    }

    // Verifies: [AC-19] [AC-20] [INV-03], documented same-batch representative.
    @Test
    @DisplayName("AC-19/20 相同业务内容按可靠标识传递归组，最早逻辑行代表，同名不同标识独立")
    void equivalentRowsShareAnEarliestRepresentativeAcrossIdentifiers() {
        List<Group> groups = conflict.group(Arrays.asList(entry(6, 201, "N2", null, "3"),
                entry(4, 202, null, "https://example.test/A", "3"),
                entry(3, 201, "N1", "https://example.test/A", "3"),
                entry(2, 201, " N1 ", null, "3")));

        assertThat(groups).hasSize(2);
        assertThat(groups.get(0).entries).extracting(entry -> entry.rowNumber).containsExactly(2, 3, 4);
        assertThat(groups.get(1).entries).extracting(entry -> entry.rowNumber).containsExactly(6);
        assertThat(groups).allSatisfy(group -> assertThat(group.issues).isEmpty());
    }

    private static Entry entry(int row, long source, String number, String url, String headcount, Evidence... evidence) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("companyName", "合成企业");
        fields.put("jobTitle", "数据分析助理");
        fields.put("headcount", headcount);
        Map<String, String> identifiers = new LinkedHashMap<>(fields);
        identifiers.put("sourcePublicationNumber", number);
        identifiers.put("originalUrl", url);
        return new Entry(row, source, number, url, fields, new PublicationMatcher().match(101, source,
                new ImportRow(row, identifiers), Arrays.asList(evidence), Collections.emptyList()));
    }

    private static Evidence evidence(long publicationId, String number, String url) {
        Evidence value = new Evidence();
        value.scopeId = 101;
        value.sourceId = 201;
        value.publicationId = publicationId;
        value.sourcePublicationNumber = number;
        value.originalUrl = url;
        return value;
    }
}
