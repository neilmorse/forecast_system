package com.yt.data.mapper;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@SpringBootTest(classes = ImportDatabaseTestConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
@Transactional
class ImportBatchMapperTest {
    private static final long SCOPE = 101;
    private static final long OTHER_SCOPE = 102;
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 26, 1, 30, 0, 123456000);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private ImportBatchMapper batches;
    @Autowired private PublicationMapper publications;

    @BeforeEach
    void checksMysqlAndSeededScope() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scope_source_policy WHERE scope_id=101 AND source_id=201",
                Integer.class)).isEqualTo(1);
    }

    // Implements: [REQ-02] [INV-07] [AC-02] [AC-18]
    @Test
    @DisplayName("AC-02/AC-18 批次和行问题可以独立核对，预览与退回均不写正式招聘发布")
    void storesPreviewAndRejectedRowsIndependentlyOfFormalPublications() {
        Batch ready = saveBatch("READY", "[]");
        Row valid = row(ready, 2);
        valid.action = "INSERT";
        valid.fields = "{\"companyName\":\"合成企业甲\",\"headcount\":\"900719925474099312345\"}";
        valid.matchSnapshot = "{}";
        assertThat(batches.insertRow(valid)).isEqualTo(1);

        Batch rejected = saveBatch("REJECTED", "[]");
        Row invalid = row(rejected, 8);
        invalid.issues = "[{\"severity\":\"ERROR\",\"code\":\"INVALID_FIELD\","
                + "\"field\":\"companyName\",\"message\":\"企业名称必填\"}]";
        assertThat(batches.insertRow(invalid)).isEqualTo(1);

        assertThat(batches.findBatch(SCOPE, ready.id)).hasValueSatisfying(batch -> {
            assertThat(batch.status).isEqualTo("READY");
            assertThat(batch.revision).isEqualTo(1);
            assertThat(batch.completedAt).isNull();
            assertThat(batch.fileDigest).containsExactly(ready.fileDigest);
        });
        assertThat(batches.findBatch(SCOPE, rejected.id)).hasValueSatisfying(batch -> {
            assertThat(batch.status).isEqualTo("REJECTED");
            assertThat(batch.completedAt).isEqualTo(TIME);
        });
        assertThat(batches.findRows(SCOPE, ready.id)).singleElement().satisfies(saved -> {
            assertThat(saved.fields).contains("900719925474099312345").doesNotContain("publishedOn");
            assertThat(saved.publicationId).isNull();
            assertThat(saved.obtainedAt).isEqualTo(TIME);
        });
        assertThat(batches.findRows(SCOPE, rejected.id)).singleElement().satisfies(saved -> {
            assertThat(saved.rowNumber).isEqualTo(8);
            assertThat(saved.issues).contains("INVALID_FIELD", "companyName", "企业名称必填");
        });
        assertThat(batches.findBatch(OTHER_SCOPE, ready.id)).isEmpty();
        assertThat(batches.findRows(OTHER_SCOPE, ready.id)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM recruitment_publication WHERE scope_id=101",
                Integer.class)).isZero();
        assertThat(publications.findEvidenceByBatch(SCOPE, ready.id)).isEmpty();
    }

    // Implements: [REQ-02] [AC-02]
    @ParameterizedTest(name = "AC-02 已生效发布和出处双向可查，人数 {0} 可精确往返")
    @NullSource
    @ValueSource(strings = "900719925474099312345")
    void roundTripsPublicationAndEvidenceFromTheSameBatchRow(String headcount) {
        Batch batch = saveBatch("READY", "[]");
        assertThat(batches.insertRow(row(batch, 2))).isEqualTo(1);
        Publication publication = publication(headcount);
        assertThat(publications.insertPublication(publication)).isEqualTo(1);
        assertThat(publication.id).isPositive();
        assertThat(publications.insertEvidence(SCOPE, publication.id, batch.id, 2)).isEqualTo(1);

        assertThat(publications.findPublication(SCOPE, publication.id)).hasValueSatisfying(saved -> {
            assertThat(saved.headcount).isEqualTo(headcount);
            assertThat(saved.publishedOn).isEqualTo(publication.publishedOn);
            assertThat(saved.effectiveAt).isEqualTo(TIME);
            assertThat(saved.recordVersion).isEqualTo(1);
        });
        Evidence evidence = publications.findEvidenceByPublication(SCOPE, publication.id).get(0);
        assertThat(evidence.id).isPositive();
        assertThat(evidence.sourceId).isEqualTo(201);
        assertThat(evidence.obtainedAt).isEqualTo(TIME);
        assertThat(evidence.batchId).isEqualTo(batch.id);
        assertThat(evidence.rowNumber).isEqualTo(2);
        assertThat(evidence.provenance).isEqualTo("合成出处");
        assertThat(publications.findEvidenceByBatch(SCOPE, batch.id)).singleElement()
                .satisfies(saved -> assertThat(saved.id).isEqualTo(evidence.id));
        assertThat(publications.findPublication(OTHER_SCOPE, publication.id)).isEmpty();
        assertThat(publications.findEvidenceByPublication(OTHER_SCOPE, publication.id)).isEmpty();
    }

    // Implements: [REQ-02] [INV-01] [AC-02] [AC-18]
    @Test
    @DisplayName("AC-02/AC-18 数据库拒绝跨范围行来源与跨范围发布证据")
    void enforcesCompositeScopeForeignKeys() {
        Batch batch = saveBatch("READY", "[]");
        Row invalid = row(batch, 2);
        invalid.sourceId = 202L;
        assertThatThrownBy(() -> batches.insertRow(invalid)).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(batches.insertRow(row(batch, 2))).isEqualTo(1);
        Publication publication = publication(null);
        publication.scopeId = OTHER_SCOPE;
        assertThat(publications.insertPublication(publication)).isEqualTo(1);
        assertThatThrownBy(() -> publications.insertEvidence(SCOPE, publication.id, batch.id, 2))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private Batch saveBatch(String status, String issues) {
        Batch batch = new Batch();
        batch.scopeId = SCOPE;
        batch.uploadedBy = 10101;
        batch.fileDigest = new byte[32];
        batch.status = status;
        batch.revision = 1;
        batch.createdAt = TIME;
        batch.completedAt = "REJECTED".equals(status) ? TIME : null;
        batch.issues = issues;
        assertThat(assertDoesNotThrow(() -> batches.insertBatch(batch))).isEqualTo(1);
        assertThat(batch.id).isPositive();
        return batch;
    }

    private static Row row(Batch batch, int number) {
        Row row = new Row();
        row.scopeId = batch.scopeId;
        row.batchId = batch.id;
        row.rowNumber = number;
        row.sourceId = 201L;
        row.obtainedAt = TIME;
        row.provenance = "合成出处";
        row.fields = "{}";
        row.issues = "[]";
        return row;
    }

    private static Publication publication(String headcount) {
        Publication publication = new Publication();
        publication.scopeId = SCOPE;
        publication.companyName = "合成企业甲";
        publication.jobTitle = "数据分析助理";
        publication.headcount = headcount;
        publication.publishedOn = headcount == null ? null : LocalDate.of(2026, 11, 25);
        publication.effectiveAt = TIME;
        publication.nameDigest = new byte[32];
        return publication;
    }
}
