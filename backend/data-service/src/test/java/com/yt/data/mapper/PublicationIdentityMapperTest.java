package com.yt.data.mapper;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static com.yt.data.mapper.PublicationIdentityMapper.ORIGINAL_URL;
import static com.yt.data.mapper.PublicationIdentityMapper.SOURCE_NUMBER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@SpringBootTest(classes = ImportDatabaseTestConfiguration.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@Transactional
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
class PublicationIdentityMapperTest {
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 11, 26, 1, 30);
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ImportBatchMapper batches;
    @Autowired private PublicationMapper publications;
    @Autowired private PublicationIdentityMapper identities;

    // Verifies: [AC-19] [AC-20] [INV-03]
    @ParameterizedTest(name = "AC-19/20 {0} 在同一授权范围唯一，其他范围可独立持有")
    @ValueSource(strings = {SOURCE_NUMBER, ORIGINAL_URL})
    void reliableIdentifierIsUniqueOnlyWithinItsScope(String kind) {
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        Evidence first = publication(101, 201, 1, digest(1));
        Evidence other = publication(101, 201, 2, digest(1));
        Evidence otherScope = publication(102, 202, 1, digest(1));
        byte[] identifier = digest(2);

        assertThat(identities.insertIdentifier(101, kind, identifier, first.publicationId, first.id)).isEqualTo(1);
        assertThat(identities.findIdentifier(102, kind, identifier)).isEmpty();
        assertThatThrownBy(() -> identities.insertIdentifier(101, kind, identifier, other.publicationId, other.id))
                .isInstanceOf(DuplicateKeyException.class);
        assertThat(identities.insertIdentifier(102, kind, identifier, otherScope.publicationId, otherScope.id)).isEqualTo(1);
        assertThat(identities.findIdentifier(101, kind, identifier)).get()
                .extracting(value -> value.publicationId, value -> value.id).containsExactly(first.publicationId, first.id);
        assertThat(identities.findIdentifier(102, kind, identifier)).get()
                .extracting(value -> value.publicationId).isEqualTo(otherScope.publicationId);
    }

    // Verifies: [AC-19] [AC-23] [INV-03]
    @Test
    @DisplayName("AC-19/23 编号与链接可同时指向一条发布，来源证据必须属于该发布与范围")
    void bothIdentifiersCanReferenceTheSamePublicationButUnrelatedEvidenceCannot() {
        Evidence first = publication(101, 201, 1, digest(1));
        Evidence other = publication(101, 201, 1, digest(1));
        Evidence outside = publication(102, 202, 1, digest(1));

        assertThat(identities.insertIdentifier(101, SOURCE_NUMBER, digest(2), first.publicationId, first.id)).isEqualTo(1);
        assertThat(identities.insertIdentifier(101, ORIGINAL_URL, digest(2), first.publicationId, first.id)).isEqualTo(1);
        assertThat(identities.findIdentifier(101, ORIGINAL_URL, digest(2))).get()
                .extracting(value -> value.originalUrl).isEqualTo(first.originalUrl);
        assertThatThrownBy(() -> identities.insertIdentifier(101, ORIGINAL_URL, digest(3), first.publicationId, other.id))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> identities.insertIdentifier(101, ORIGINAL_URL, digest(3), first.publicationId, outside.id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // Verifies: [AC-20] [AC-23]
    @Test
    @DisplayName("AC-20/23 同名候选保留范围内独立发布及记录版本")
    void returnsOnlySameScopeNameCandidatesAndTheirVersions() {
        Evidence first = publication(101, 201, 1, digest(1));
        Evidence second = publication(101, 201, 3, digest(1));
        publication(101, 201, 2, digest(2));
        publication(102, 202, 1, digest(1));

        assertThat(identities.findNameCandidates(101, digest(1))).extracting(value -> value.id, value -> value.recordVersion)
                .containsExactly(tuple(first.publicationId, 1L), tuple(second.publicationId, 3L));
    }

    private Evidence publication(long scopeId, long sourceId, long version, byte[] nameDigest) {
        Publication publication = new Publication();
        publication.scopeId = scopeId;
        publication.companyName = "合成企业";
        publication.jobTitle = "数据分析助理";
        publication.effectiveAt = TIME;
        publication.nameDigest = nameDigest;
        assertThat(publications.insertPublication(publication)).isEqualTo(1);
        jdbc.update("UPDATE recruitment_publication SET record_version=? WHERE id=?", version, publication.id);
        Batch batch = new Batch();
        batch.scopeId = scopeId;
        batch.uploadedBy = 10101;
        batch.fileDigest = digest(0);
        batch.status = "COMMITTED";
        batch.revision = 1;
        batch.createdAt = TIME;
        batch.completedAt = TIME;
        batch.issues = "[]";
        assertThat(batches.insertBatch(batch)).isEqualTo(1);
        Row row = new Row();
        row.scopeId = scopeId;
        row.batchId = batch.id;
        row.rowNumber = 2;
        row.sourceId = sourceId;
        row.obtainedAt = TIME;
        row.originalUrl = "https://recruitment.example.test/Notices/A?ref=1";
        row.sourcePublicationNumber = "S-01";
        row.publicationId = publication.id;
        row.action = "INSERT";
        row.fields = "{}";
        row.issues = "[]";
        assertThat(batches.insertRow(row)).isEqualTo(1);
        assertThat(publications.insertEvidence(scopeId, publication.id, batch.id, row.rowNumber)).isEqualTo(1);
        return publications.findEvidenceByBatch(scopeId, batch.id).get(0);
    }

    private static byte[] digest(int marker) {
        byte[] bytes = new byte[32];
        bytes[0] = (byte) marker;
        return bytes;
    }
}
