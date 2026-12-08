package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ColumnMappingMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.ImportDatabaseTestConfiguration;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SuccessfulImportMapper;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.UploadLimits;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.security.AuthorizationClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static com.yt.data.mapper.PublicationIdentityMapper.ORIGINAL_URL;
import static com.yt.data.mapper.PublicationIdentityMapper.SOURCE_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;

@SpringBootTest(classes = ImportDatabaseTestConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
class ReviewPreviewTest {
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 26, 1, 30);
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ColumnMappingMapper mappings;
    @Autowired private ImportBatchMapper batches;
    @Autowired private PublicationMapper publications;
    @Autowired private PublicationIdentityMapper identities;
    @Autowired private SourcePolicyMapper scopes;
    @Autowired private SuccessfulImportMapper successfulFiles;
    @Autowired private PlatformTransactionManager transactions;
    private final ObjectMapper json = new ObjectMapper();
    private final Jwt jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("10101").build();
    private final AuthorizationClient authorization = mock(AuthorizationClient.class);
    private JsonNode fixture;
    private long scopeId;
    private ImportPreviewService previews;
    private ImportSubmitService submissions;
    private ImportBatchVisibility visibility;

    @BeforeEach
    void preparesAnIndependentMysqlScope() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        scopeId = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);
        jdbc.update("INSERT INTO scope_control (scope_id) VALUES (?)", scopeId);
        assertThat(jdbc.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, retain_fields, display_fields FROM scope_source_policy "
                + "WHERE (scope_id=101 AND source_id=201) OR (scope_id=102 AND source_id=202)", scopeId)).isEqualTo(2);
        fixture = ImportCaseFiles.load();
        SourcePolicy sourcePolicy = new SourcePolicy(scopes, json);
        PublicationQueryService publicationQueries = new PublicationQueryService(authorization, publications, scopes, sourcePolicy);
        visibility = new ImportBatchVisibility(batches, scopes, sourcePolicy, json, publicationQueries);
        SuccessfulImports successful = new SuccessfulImports(successfulFiles, batches, visibility, sourcePolicy);
        ReviewPreview review = new ReviewPreview(identities, publications, publicationQueries, sourcePolicy);
        previews = new ImportPreviewService(authorization, scopes, sourcePolicy, batches,
                review, successful, transactions, json,
                new CsvImportParser(), new ExcelImportParser(), new ImportRowValidator(), new UploadLimits("1MB", "16MB", 10000, 4),
                mappings, visibility);
        submissions = new ImportSubmitService(authorization, scopes, sourcePolicy, batches, publications,
                identities, transactions, visibility, successful, review, json);
    }

    @AfterEach
    void removesOnlyTheTestScope() {
        if (scopeId == 0) {
            return;
        }
        for (String table : Arrays.asList("successful_import", "import_field_change", "publication_field_source", "publication_identifier",
                "publication_source", "import_row", "import_batch", "recruitment_publication", "scope_source_policy", "scope_control")) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = ?)", Boolean.class, table))) {
                jdbc.update("DELETE FROM " + table + " WHERE scope_id=?", scopeId);
            }
        }
    }

    // Verifies: [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [INV-07]
    @ParameterizedTest(name = "AC-19/20/21/22/23 {0} 混合预览持久化行决策、差异及命中和未命中快照")
    @EnumSource(Format.class)
    void storesRecoverableReviewWithoutWritingToOfficialTables(Format format) throws Exception {
        Evidence existing = seed("first", 4, true);
        Evidence legacy = seed("educationMissing", 2, false);
        List<Map<String, Object>> before = officialPublications();
        List<Map<String, Object>> identitiesBefore = officialIdentities();
        ((ObjectNode) fixture.required("rows").required("headcountChange")).put("originalUrl", "https://example.test/new?ref=2");
        addCase("mixed", "headcountChange", "educationMissing", "differentIdentifiers", "missingIdentifiers");

        Batch preview = preview("mixed", "upload", format);

        assertThat(preview.status).isEqualTo("REVIEW_REQUIRED");
        assertThat(preview.completedAt).isNull();
        assertThat(batches.findBatch(scopeId, preview.id)).get().extracting(batch -> batch.status).isEqualTo("REVIEW_REQUIRED");
        List<Row> rows = batches.findRows(scopeId, preview.id);
        assertThat(rows).extracting(row -> row.rowNumber, row -> row.action, row -> row.publicationId)
                .containsExactly(tuple(2, "UPDATE", existing.publicationId), tuple(3, "SKIP", legacy.publicationId),
                        tuple(4, "INSERT", null), tuple(5, "INSERT", null));
        JsonNode snapshot = json.readTree(rows.get(0).matchSnapshot);
        assertThat(snapshot.required("publicationId").longValue()).isEqualTo(existing.publicationId);
        assertThat(snapshot.required("recordVersion").longValue()).isEqualTo(4);
        JsonNode identifierHits = snapshot.required("identifiers");
        assertThat(identifierHits).hasSize(2);
        assertThat(identifierHits.get(0).required("kind").textValue()).isEqualTo(SOURCE_NUMBER);
        assertThat(identifierHits.get(0).required("publicationId").longValue()).isEqualTo(existing.publicationId);
        assertThat(identifierHits.get(1).required("kind").textValue()).isEqualTo(ORIGINAL_URL);
        assertThat(identifierHits.get(1).required("digest").textValue()).matches("[0-9a-f]{64}");
        assertThat(identifierHits.get(1).required("publicationId").isNull()).isTrue();
        assertThat(json.readTree(rows.get(2).matchSnapshot).required("candidatePublicationIds").get(0).longValue())
                .isEqualTo(existing.publicationId);
        assertThat(codes(rows.get(2))).containsExactly("POSSIBLE_DUPLICATE");
        assertThat(codes(rows.get(3))).containsExactly("MISSING_PUBLICATION_IDENTIFIERS");
        assertThat(batches.findChanges(scopeId, preview.id))
                .extracting(change -> change.rowNumber, change -> change.field, change -> change.previousValue,
                        change -> change.proposedValue, change -> change.previousEvidenceId)
                .containsExactly(tuple(2, "headcount", "3", "5", existing.id));
        assertThat(officialPublications()).isEqualTo(before);
        assertThat(officialIdentities()).isEqualTo(identitiesBefore);
    }

    // Verifies: [AC-19] [AC-26] [INV-07], plan B3.
    @ParameterizedTest(name = "AC-19/26 {0} 整批退回，正式发布、标识和归属保持原样")
    @ValueSource(strings = {"same-batch-content-conflict", "different-publications-for-two-identifiers"})
    void rejectsConflictsBeforeMakingAnyOfficialChanges(String scenario) throws Exception {
        boolean sameBatch = scenario.equals("same-batch-content-conflict");
        if (sameBatch) {
            seed("educationMissing", 1, true);
        } else {
            seed("first", 1, true);
            seed("differentIdentifiers", 1, true);
        }
        List<Map<String, Object>> before = officialPublications();
        List<Map<String, Object>> identitiesBefore = officialIdentities();
        Batch preview = preview(scenario, sameBatch ? "conflicting-headcount" : "conflicting-identifiers", Format.CSV);

        assertThat(preview.status).isEqualTo("REJECTED");
        assertThat(preview.completedAt).isNotNull();
        List<Row> rows = batches.findRows(scopeId, preview.id);
        for (Row row : rows) {
            assertThat(row.action).isNull();
            assertThat(row.publicationId).isNull();
            JsonNode issues = json.readTree(row.issues);
            if (sameBatch) {
                assertThat(issues).hasSize(1);
                assertThat(issues.get(0).required("field").textValue()).isEqualTo("headcount");
            } else {
                assertThat(issues).hasSize(2);
                assertThat(issues.get(0).required("field").textValue()).isEqualTo("sourcePublicationNumber");
                assertThat(issues.get(1).required("field").textValue()).isEqualTo("originalUrl");
            }
            assertThat(codes(row)).containsOnly("DUPLICATE_CONTENT_CONFLICT");
        }
        assertThat(officialPublications()).isEqualTo(before);
        assertThat(officialIdentities()).isEqualTo(identitiesBefore);
    }

    // Verifies: [AC-19] [AC-20] [INV-03]
    @Test
    @DisplayName("AC-19/20 同批相同发布只选最早行，刊载同名不同标识仍拟新增并警告")
    void keepsIndependentSameNameRowsAndSkipsOnlyEquivalentRows() throws Exception {
        addCase("same-batch", "first", "firstNewEvidence", "differentIdentifiers");
        Batch preview = preview("same-batch", "upload", Format.CSV);

        assertThat(preview.status).isEqualTo("READY");
        List<Row> rows = batches.findRows(scopeId, preview.id);
        assertThat(rows).extracting(row -> row.action).containsExactly("INSERT", "SKIP", "INSERT");
        assertThat(codes(rows.get(1))).isEmpty();
        assertThat(codes(rows.get(2))).containsExactly("POSSIBLE_DUPLICATE");
        assertThat(officialPublications()).isEmpty();
    }

    // Verifies: [AC-20] [INV-07]. Warning-only rows still use the previously supported INSERT path.
    @Test
    @DisplayName("AC-20 有出处的无标识招聘发布仅警告，仍可走新增提交")
    void warningOnlyInsertDoesNotBlockTheExistingInsertSubmission() throws Exception {
        addCase("warning", "missingIdentifiers");
        Batch preview = preview("warning", "upload", Format.CSV);
        assertThat(codes(batches.findRows(scopeId, preview.id).get(0))).containsExactly("MISSING_PUBLICATION_IDENTIFIERS");
        assertThat(submissions.submit(jwt, scopeId, preview.id, preview.revision).batch.status).isEqualTo("COMMITTED");
        assertThat(officialPublications()).hasSize(1);
    }

    // Verifies: [AC-20] [AC-25] [INV-01].
    @Test
    @DisplayName("AC-20/25 隐藏来源的候选不提示，可靠标识命中不可查看发布时阻止预览")
    void hiddenPublicationIsNeitherACandidateWarningNorAnExposedMatch() throws Exception {
        seed("first", 1, true);
        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=201", scopeId);
        ((ObjectNode) fixture.required("rows").required("differentIdentifiers")).put("sourceChannel", "合成招聘公告乙");
        ((ObjectNode) fixture.required("rows").required("firstNewEvidence")).put("sourceChannel", "合成招聘公告乙");
        addCase("different", "differentIdentifiers");
        addCase("matched", "firstNewEvidence");
        Batch preview = preview("different", "upload", Format.CSV);
        assertThat(codes(batches.findRows(scopeId, preview.id).get(0))).isEmpty();

        assertThatThrownBy(() -> preview("matched", "upload", Format.CSV))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(batches.findBatches(scopeId)).hasSize(2);
    }

    // Verifies: [AC-19] [AC-26] [INV-03]. An indexed digest never substitutes for the retained identifier value.
    @Test
    @DisplayName("AC-19/26 标识摘要命中但完整值不符时按行退回")
    void digestHitWithDifferentIdentifierDoesNotAttachARecord() throws Exception {
        seed("first", 1, true);
        String differentNumber = ImportCaseFiles.rowFields(fixture, "differentIdentifiers").get("sourcePublicationNumber");
        assertThat(jdbc.update("UPDATE publication_identifier SET identifier_digest=? WHERE scope_id=? AND kind=?",
                digest("201", differentNumber), scopeId, SOURCE_NUMBER)).isEqualTo(1);
        addCase("digest-conflict", "differentIdentifiers");
        List<Map<String, Object>> before = officialIdentities();

        Batch preview = preview("digest-conflict", "upload", Format.CSV);

        assertThat(preview.status).isEqualTo("REJECTED");
        Row row = batches.findRows(scopeId, preview.id).get(0);
        assertThat(row.publicationId).isNull();
        assertThat(codes(row)).containsExactly("DUPLICATE_CONTENT_CONFLICT");
        assertThat(json.readTree(row.issues).get(0).required("field").textValue()).isEqualTo("sourcePublicationNumber");
        assertThat(officialIdentities()).isEqualTo(before);
    }

    // Verifies: [AC-21] [AC-22]. No old evidence is attached to a field that had no previous value.
    @Test
    @DisplayName("AC-21/22 旧空新有可恢复为待核验差异，旧值和旧出处均为空")
    void persistsAnUnconfirmedSupplementWithoutInventingOldEvidence() throws Exception {
        seed("educationMissing", 2, true);
        Batch preview = preview("confirmed-supplement", "education-supplement", Format.XLSX);

        assertThat(preview.status).isEqualTo("REVIEW_REQUIRED");
        assertThat(batches.findChanges(scopeId, preview.id)).extracting(change -> change.field,
                change -> change.previousValue, change -> change.proposedValue, change -> change.previousEvidenceId)
                .containsExactly(tuple("education", null, "本科", null));
    }

    // Verifies: [AC-25] [INV-01]. A second source authorizes its row, not a revoked existing publication.
    @Test
    @DisplayName("AC-25 旧来源撤权后恢复预览不披露已匹配的正式发布")
    void recoveringAPreviewDoesNotExposeAPublicationAfterRevocation() throws Exception {
        Evidence existing = seed("first", 1, true);
        ((ObjectNode) fixture.required("rows").required("firstNewEvidence")).put("sourceChannel", "合成招聘公告乙");
        addCase("matched", "firstNewEvidence");
        Batch preview = preview("matched", "upload", Format.CSV);
        assertThat(visibility.find(scopeId, preview.id, jwt.getSubject())).get().extracting(result -> result.rows.get(0).publicationId)
                .isEqualTo(existing.publicationId);

        jdbc.update("UPDATE scope_source_policy SET display_fields=JSON_ARRAY() WHERE scope_id=? AND source_id=201", scopeId);

        assertThat(visibility.find(scopeId, preview.id, jwt.getSubject())).get().extracting(result -> result.rows.get(0))
                .satisfies(row -> {
                    assertThat(row.publicationId).isNull();
                    assertThat(row.action).isNull();
                    assertThat(row.sources.get(0)).containsEntry("sourceChannel", "合成招聘公告乙");
                });
    }

    private void addCase(String scenario, String... rows) {
        ((ObjectNode) fixture.required("cases")).putObject(scenario).putObject("files").putArray("upload")
                .addAll(Arrays.stream(rows).map(json.getNodeFactory()::textNode).collect(Collectors.toList()));
    }

    private Batch preview(String scenario, String file, Format format) throws Exception {
        byte[] bytes = ImportCaseFiles.generate(fixture, scenario, format).get(file);
        return previews.preview(jwt, scopeId, "review." + format.name().toLowerCase(Locale.ROOT), new ByteArrayInputStream(bytes)).batch;
    }

    private List<String> codes(Row row) throws Exception {
        assertThat(row.issues).isNotNull();
        return Arrays.stream(json.readValue(row.issues, ImportBatchVisibility.Issue[].class))
                .map(issue -> issue.code).collect(Collectors.toList());
    }

    private List<Map<String, Object>> officialPublications() {
        return jdbc.queryForList("SELECT id, company_name, job_title, headcount, education, record_version "
                + "FROM recruitment_publication WHERE scope_id=? ORDER BY id", scopeId);
    }

    private List<Map<String, Object>> officialIdentities() {
        return jdbc.queryForList("SELECT kind, HEX(identifier_digest) AS digest, publication_id, evidence_id "
                + "FROM publication_identifier WHERE scope_id=? ORDER BY kind, identifier_digest", scopeId);
    }

    private Evidence seed(String rowName, long version, boolean registerIdentifiers) throws Exception {
        Map<String, String> fields = ImportCaseFiles.rowFields(fixture, rowName);
        Publication publication = new Publication();
        publication.scopeId = scopeId;
        publication.companyName = fields.get("companyName");
        publication.jobTitle = fields.get("jobTitle");
        publication.headcount = fields.get("headcount");
        publication.education = fields.get("education");
        publication.effectiveAt = TIME;
        publication.nameDigest = digest(publication.companyName, publication.jobTitle);
        assertThat(publications.insertPublication(publication)).isEqualTo(1);
        jdbc.update("UPDATE recruitment_publication SET record_version=? WHERE id=?", version, publication.id);
        Batch batch = new Batch();
        batch.scopeId = scopeId;
        batch.status = "COMMITTED";
        batch.fileDigest = digest(rowName);
        batch.uploadedBy = 10101;
        batch.revision = 1;
        batch.createdAt = TIME;
        batch.completedAt = TIME;
        batch.issues = "[]";
        assertThat(batches.insertBatch(batch)).isEqualTo(1);
        Row row = new Row();
        row.scopeId = scopeId;
        row.batchId = batch.id;
        row.rowNumber = 2;
        row.sourceId = 201L;
        row.obtainedAt = TIME;
        row.sourcePublicationNumber = fields.get("sourcePublicationNumber");
        row.originalUrl = fields.get("originalUrl");
        row.provenance = fields.get("provenance");
        row.publicationId = publication.id;
        row.action = "INSERT";
        row.fields = "{}";
        row.matchSnapshot = "{}";
        row.issues = "[]";
        assertThat(batches.insertRow(row)).isEqualTo(1);
        assertThat(publications.insertEvidence(scopeId, publication.id, batch.id, 2)).isEqualTo(1);
        Evidence evidence = publications.findEvidenceByBatch(scopeId, batch.id).get(0);
        if (registerIdentifiers) {
            assertThat(identities.insertIdentifier(scopeId, SOURCE_NUMBER, digest("201", row.sourcePublicationNumber),
                    publication.id, evidence.id)).isEqualTo(1);
            assertThat(identities.insertIdentifier(scopeId, ORIGINAL_URL, digest(row.originalUrl), publication.id, evidence.id))
                    .isEqualTo(1);
        }
        return evidence;
    }

    private static byte[] digest(String... values) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String value : values) {
            byte[] bytes = value.trim().getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        return digest.digest();
    }
}
