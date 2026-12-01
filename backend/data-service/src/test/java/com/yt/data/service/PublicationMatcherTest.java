package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportRow;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PublicationMatcherTest {
    private static final long SCOPE = 101L;
    private static final long SOURCE = 201L;
    private static final long PUBLICATION = 42L;
    private final PublicationMatcher matcher = new PublicationMatcher();

    // Verifies: [AC-19] [AC-20] [INV-03]
    @ParameterizedTest(name = "{0}")
    @MethodSource("reliableIdentifiers")
    void reliableIdentifiersMatchExactlyWithinTheAuthorizationScope(String description, ImportRow row,
                                                                    Evidence evidence, boolean numberMatches,
                                                                    boolean urlMatches) {
        PublicationMatcher.Match match = matcher.match(SCOPE, SOURCE, row, Collections.singletonList(evidence),
                Collections.emptyList());

        assertThat(match.getSourcePublicationNumberMatches())
                .containsExactlyElementsOf(numberMatches ? Collections.singleton(PUBLICATION) : Collections.emptySet());
        assertThat(match.getOriginalUrlMatches())
                .containsExactlyElementsOf(urlMatches ? Collections.singleton(PUBLICATION) : Collections.emptySet());
        if (numberMatches || urlMatches) {
            assertThat(match.getPublicationId()).contains(PUBLICATION);
        } else {
            assertThat(match.getPublicationId()).isEmpty();
        }
        assertThat(match.getWarnings()).isEmpty();
    }

    static Stream<Arguments> reliableIdentifiers() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, "first");
        String number = first.get("sourcePublicationNumber");
        String url = first.get("originalUrl");
        Evidence sameSource = evidence(SCOPE, SOURCE, " " + number + " ", " " + url + " ");
        Evidence differentSource = evidence(SCOPE, 202L, number, url);
        Evidence differentScope = evidence(102L, SOURCE, number, url);
        return Stream.of(
                Arguments.of("[AC-19] 同来源同编号在去除首尾空白后确认为同次发布",
                        row(fixture, " \t" + number + " ", ""), sameSource, true, false),
                Arguments.of("[AC-19] 相同原始链接在去除首尾空白后识别跨来源的同次发布",
                        row(fixture, "", " " + url + "\t"), differentSource, false, true),
                Arguments.of("[AC-19] 两个可靠标识都可指向同次发布",
                        row(fixture, number, url), sameSource, true, true),
                Arguments.of("[AC-20] 不同来源的相同编号不建立发布身份",
                        row(fixture, number, ""), differentSource, false, false),
                Arguments.of("[AC-20] 发布编号保留大小写",
                        row(fixture, "000-Review-A", ""), sameSource, false, false),
                Arguments.of("[AC-20] 发布编号内部空白保持原样",
                        row(fixture, "000-REVIEW- A", ""), sameSource, false, false),
                Arguments.of("[AC-20] 原始链接保留大小写",
                        row(fixture, "", url.replace("/Review/", "/review/")), sameSource, false, false),
                Arguments.of("[AC-20] 原始链接保留查询参数",
                        row(fixture, "", url.replace("notice=1", "notice=2")), sameSource, false, false),
                Arguments.of("[AC-20][INV-01] 其他授权范围的两个相同标识均不可命中",
                        row(fixture, number, url), differentScope, false, false));
    }

    // Verifies: [AC-20] [INV-01] [INV-03]
    @ParameterizedTest(name = "{0}")
    @MethodSource("sameNameCandidates")
    void sameNamesOnlyProduceCandidateWarnings(String description, ImportRow row, Evidence existingEvidence,
                                               Publication visibleCandidate, boolean sameName, String... warnings) {
        PublicationMatcher.Match match = matcher.match(SCOPE, SOURCE, row, Collections.singletonList(existingEvidence),
                Collections.singletonList(visibleCandidate));

        assertThat(match.getPublicationId()).isEmpty();
        assertThat(match.getCandidatePublicationIds())
                .containsExactlyElementsOf(sameName ? Collections.singleton(PUBLICATION) : Collections.emptySet());
        assertThat(match.getWarnings()).containsExactlyInAnyOrder(warnings);
    }

    static Stream<Arguments> sameNameCandidates() throws IOException {
        JsonNode fixture = ImportCaseFiles.load();
        ImportRow missingIdentifiers = new ImportRow(2, ImportCaseFiles.rowFields(fixture, "missingIdentifiers"));
        ImportRow distinctIdentifiers = new ImportRow(4, ImportCaseFiles.rowFields(fixture, "differentIdentifiers"));
        Map<String, String> first = ImportCaseFiles.rowFields(fixture, "first");
        Map<String, String> missing = missingIdentifiers.getFields();
        String company = first.get("companyName");
        String job = first.get("jobTitle");
        Evidence existingEvidence = evidence(SCOPE, SOURCE, first.get("sourcePublicationNumber"), first.get("originalUrl"));
        return Stream.of(
                Arguments.of("[AC-20] 有出处但无可靠标识可新增并提示跨文件重复无法可靠判断",
                        missingIdentifiers, existingEvidence, publication(SCOPE, company, job), false,
                        new String[]{"MISSING_PUBLICATION_IDENTIFIERS"}),
                Arguments.of("[AC-20] 企业和岗位同名但标识不同仅提示疑似重复",
                        distinctIdentifiers, existingEvidence, publication(SCOPE, " " + company, job + " "), true,
                        new String[]{"POSSIBLE_DUPLICATE"}),
                Arguments.of("[AC-20] 同名且无可靠标识可同时给出两类警告",
                        missingIdentifiers, existingEvidence, publication(SCOPE, missing.get("companyName"), missing.get("jobTitle")), true,
                        new String[]{"MISSING_PUBLICATION_IDENTIFIERS", "POSSIBLE_DUPLICATE"}),
                Arguments.of("[AC-20] 仅企业同名不足以提示疑似重复",
                        distinctIdentifiers, existingEvidence, publication(SCOPE, company, "数据整理助理"), false, new String[0]),
                Arguments.of("[AC-20][INV-01] 其他授权范围内的同名发布不产生提示",
                        distinctIdentifiers, existingEvidence, publication(102L, company, job), false, new String[0]));
    }

    private static ImportRow row(JsonNode fixture, String number, String url) {
        Map<String, String> fields = ImportCaseFiles.rowFields(fixture, "first");
        fields.put("sourcePublicationNumber", number);
        fields.put("originalUrl", url);
        return new ImportRow(2, fields);
    }

    private static Evidence evidence(long scopeId, long sourceId, String number, String url) {
        Evidence evidence = new Evidence();
        evidence.scopeId = scopeId;
        evidence.sourceId = sourceId;
        evidence.publicationId = PUBLICATION;
        evidence.sourcePublicationNumber = number;
        evidence.originalUrl = url;
        return evidence;
    }

    private static Publication publication(long scopeId, String companyName, String jobTitle) {
        Publication publication = new Publication();
        publication.scopeId = scopeId;
        publication.id = PUBLICATION;
        publication.companyName = companyName;
        publication.jobTitle = jobTitle;
        return publication;
    }
}
