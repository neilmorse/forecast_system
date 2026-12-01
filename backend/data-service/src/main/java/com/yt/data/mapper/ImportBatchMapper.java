package com.yt.data.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ImportBatchMapper {
    String BATCH_COLUMNS = "id, scope_id AS scopeId, uploaded_by AS uploadedBy, file_digest AS fileDigest, "
            + "status, revision, created_at AS createdAt, completed_at AS completedAt, issues";

    // Implements: [REQ-02] [AC-02] [AC-18]
    @Insert("INSERT INTO import_batch (scope_id, uploaded_by, file_digest, status, revision, created_at, completed_at, issues) "
            + "VALUES (#{scopeId}, #{uploadedBy}, #{fileDigest}, #{status}, #{revision}, #{createdAt}, "
            + "#{completedAt}, #{issues})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertBatch(Batch batch);

    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId} AND id = #{batchId}")
    Optional<Batch> findBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId}")
    List<Batch> findBatches(@Param("scopeId") long scopeId);

    // Implements: [REQ-02] [INV-07] [AC-25]. The range control row is locked first.
    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId} AND id = #{batchId} FOR UPDATE")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Batch> lockBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Update("UPDATE import_row SET publication_id = #{publicationId} WHERE scope_id = #{scopeId} "
            + "AND batch_id = #{batchId} AND `row_number` = #{rowNumber} AND action IN ('INSERT','SKIP') AND publication_id IS NULL")
    int linkPublishedRow(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                         @Param("rowNumber") int rowNumber, @Param("publicationId") long publicationId);

    @Update("UPDATE import_batch SET status = 'COMMITTED', completed_at = #{completedAt} "
            + "WHERE scope_id = #{scopeId} AND id = #{batchId} AND status = 'READY' AND revision = #{revision}")
    int commitBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                    @Param("revision") long revision, @Param("completedAt") LocalDateTime completedAt);

    @Update("UPDATE import_row SET issues=#{issues} WHERE scope_id=#{scopeId} AND batch_id=#{batchId} AND `row_number`=#{rowNumber}")
    int saveRowIssues(Row row);

    @Update("UPDATE import_batch SET status='REJECTED', completed_at=#{completedAt} WHERE scope_id=#{scopeId} "
            + "AND id=#{batchId} AND revision=#{revision} AND status IN ('READY','REVIEW_REQUIRED')")
    int rejectBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                    @Param("revision") long revision, @Param("completedAt") LocalDateTime completedAt);

    @Insert("INSERT INTO import_row (scope_id, batch_id, `row_number`, source_id, obtained_at, source_publication_number, "
            + "original_url, provenance, publication_id, action, fields, match_snapshot, issues, source_missing) "
            + "VALUES (#{scopeId}, #{batchId}, #{rowNumber}, #{sourceId}, #{obtainedAt}, #{sourcePublicationNumber}, "
            + "#{originalUrl}, #{provenance}, #{publicationId}, #{action}, #{fields}, #{matchSnapshot}, #{issues}, #{sourceMissing})")
    int insertRow(Row row);

    @Select("SELECT scope_id AS scopeId, batch_id AS batchId, `row_number` AS rowNumber, source_id AS sourceId, "
            + "obtained_at AS obtainedAt, source_publication_number AS sourcePublicationNumber, original_url AS originalUrl, "
            + "provenance, publication_id AS publicationId, action, fields, match_snapshot AS matchSnapshot, issues, "
            + "source_missing AS sourceMissing "
            + "FROM import_row WHERE scope_id = #{scopeId} AND batch_id = #{batchId} ORDER BY `row_number`")
    List<Row> findRows(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    // Implements: [AC-21] [AC-22]. The preview and its pending changes are saved in the same transaction.
    @Insert("INSERT INTO import_field_change (scope_id, batch_id, `row_number`, field_code, previous_value, "
            + "proposed_value, previous_evidence_id) VALUES (#{scopeId}, #{batchId}, #{rowNumber}, #{field}, "
            + "#{previousValue}, #{proposedValue}, #{previousEvidenceId})")
    int insertChange(FieldChange change);

    @Select("SELECT c.scope_id AS scopeId, c.batch_id AS batchId, c.`row_number` AS rowNumber, c.field_code AS field, "
            + "c.previous_value AS previousValue, c.proposed_value AS proposedValue, c.previous_evidence_id AS previousEvidenceId, "
            + "r.source_id AS sourceId, e.source_id AS previousSourceId, c.basis, c.confirmed_by AS confirmedBy, "
            + "c.confirmed_at AS confirmedAt FROM import_field_change c JOIN import_row r ON r.scope_id=c.scope_id "
            + "AND r.batch_id=c.batch_id AND r.`row_number`=c.`row_number` LEFT JOIN publication_source e "
            + "ON e.scope_id=c.scope_id AND e.id=c.previous_evidence_id "
            + "WHERE c.scope_id=#{scopeId} AND c.batch_id=#{batchId} ORDER BY c.`row_number`, c.field_code")
    List<FieldChange> findChanges(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    final class FieldChange {
        public long scopeId;
        public long batchId;
        public int rowNumber;
        public String field;
        public String previousValue;
        public String proposedValue;
        public Long previousEvidenceId;
        public Long sourceId;
        public Long previousSourceId;
        public String basis;
        public Long confirmedBy;
        public LocalDateTime confirmedAt;
    }

    final class Batch {
        public long id;
        public long scopeId;
        public long uploadedBy;
        public byte[] fileDigest;
        public String status;
        public long revision;
        public LocalDateTime createdAt;
        public LocalDateTime completedAt;
        public String issues;
    }

    final class Row {
        public long scopeId;
        public long batchId;
        public int rowNumber;
        public Long sourceId;
        public boolean sourceMissing;
        public LocalDateTime obtainedAt;
        public String sourcePublicationNumber;
        public String originalUrl;
        public String provenance;
        public Long publicationId;
        public String action;
        public String fields;
        public String matchSnapshot;
        public String issues;
    }
}
