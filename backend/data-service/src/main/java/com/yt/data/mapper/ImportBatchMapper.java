package com.yt.data.mapper;

import com.yt.data.parse.ImportTemplate.ColumnMapping;
import org.apache.ibatis.annotations.Delete;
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
    String BATCH_COLUMNS = "id, scope_id AS scopeId, uploaded_by AS uploadedBy, file_digest AS fileDigest, sheet_index AS sheetIndex, "
            + "status, revision, file_name AS fileName, processed_at AS processedAt, created_at AS createdAt, completed_at AS completedAt, issues";

    // Implements: [REQ-02] [AC-02] [AC-18]
    @Insert("INSERT INTO import_batch (scope_id, uploaded_by, file_digest, sheet_index, status, revision, file_name, processed_at, created_at, completed_at, issues) "
            + "VALUES (#{scopeId}, #{uploadedBy}, #{fileDigest}, #{sheetIndex}, #{status}, #{revision}, #{fileName}, #{processedAt}, #{createdAt}, "
            + "#{completedAt}, #{issues})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertBatch(Batch batch);

    // Implements: [REQ-02] [AC-24] [AC-27]. A new position is unconfirmed.
    @Insert("INSERT INTO import_column_mapping (scope_id, batch_id, source_index, source_name, target_field, match_method, samples) "
            + "VALUES (#{batch.scopeId}, #{batch.id}, #{column.sourceIndex}, #{name}, #{column.targetField}, #{column.matchMethod}, #{samples})")
    int insertColumn(@Param("batch") Batch batch, @Param("column") ColumnMapping column,
                     @Param("name") String approvedName, @Param("samples") String samples);

    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId} AND id = #{batchId}")
    Optional<Batch> findBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId}")
    List<Batch> findBatches(@Param("scopeId") long scopeId);

    // Implements: [REQ-02] [INV-07] [AC-25]. The range control row is locked first.
    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId} AND id = #{batchId} FOR UPDATE")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Batch> lockBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    // Implements: [AC-18] [AC-23] [AC-30]. Caller holds the scope and batch locks.
    @Update("UPDATE import_batch SET status=#{status}, revision=revision+1, processed_at=#{processedAt}, "
            + "completed_at=#{completedAt}, issues=#{issues} WHERE scope_id=#{scopeId} AND id=#{id} AND revision=#{revision} "
            + "AND status IN ('PENDING_VALIDATION','READY','REVIEW_REQUIRED')")
    int updatePreview(Batch batch);

    @Delete("DELETE FROM import_field_change WHERE scope_id=#{scopeId} AND batch_id=#{batchId}")
    int deleteChanges(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Delete("DELETE FROM import_row WHERE scope_id=#{scopeId} AND batch_id=#{batchId}")
    int deleteRows(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Update("UPDATE import_row SET publication_id = #{publicationId} WHERE scope_id = #{scopeId} "
            + "AND batch_id = #{batchId} AND `row_number` = #{rowNumber} AND action IN ('INSERT','SKIP') AND publication_id IS NULL")
    int linkPublishedRow(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                         @Param("rowNumber") int rowNumber, @Param("publicationId") long publicationId);

    // Implements: [AC-19] [AC-31]. Persist both terminal timestamps in the same update.
    @Update("UPDATE import_batch SET status = 'COMMITTED', completed_at = #{completedAt}, processed_at = #{completedAt} "
            + "WHERE scope_id = #{scopeId} AND id = #{batchId} AND status = 'READY' AND revision = #{revision}")
    int commitBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                    @Param("revision") long revision, @Param("completedAt") LocalDateTime completedAt);

    @Update("UPDATE import_row SET issues=#{issues} WHERE scope_id=#{scopeId} AND batch_id=#{batchId} AND `row_number`=#{rowNumber}")
    int saveRowIssues(Row row);

    // Implements: [AC-22] [AC-23] [INV-07].
    @Update("UPDATE import_batch SET status='REJECTED', completed_at=#{completedAt}, processed_at=#{completedAt}, issues=#{issues} WHERE scope_id=#{scopeId} "
            + "AND id=#{id} AND revision=#{revision} AND status IN ('READY','REVIEW_REQUIRED')")
    int rejectBatch(Batch batch);

    @Insert("INSERT INTO import_row (scope_id, batch_id, `row_number`, source_id, obtained_at, source_publication_number, "
            + "original_url, provenance, publication_id, action, fields, match_snapshot, issues, source_missing, missing_analysis_fields) "
            + "VALUES (#{scopeId}, #{batchId}, #{rowNumber}, #{sourceId}, #{obtainedAt}, #{sourcePublicationNumber}, "
            + "#{originalUrl}, #{provenance}, #{publicationId}, #{action}, #{fields}, #{matchSnapshot}, #{issues}, #{sourceMissing}, #{missingAnalysisFields})")
    int insertRow(Row row);

    @Select("SELECT scope_id AS scopeId, batch_id AS batchId, `row_number` AS rowNumber, source_id AS sourceId, "
            + "obtained_at AS obtainedAt, source_publication_number AS sourcePublicationNumber, original_url AS originalUrl, "
            + "provenance, publication_id AS publicationId, action, fields, match_snapshot AS matchSnapshot, issues, "
            + "source_missing AS sourceMissing, missing_analysis_fields AS missingAnalysisFields "
            + "FROM import_row WHERE scope_id = #{scopeId} AND batch_id = #{batchId} ORDER BY `row_number`")
    List<Row> findRows(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    // Implements: [AC-21] [AC-22]. The preview and its pending changes are saved in the same transaction.
    @Insert("INSERT INTO import_field_change (scope_id, batch_id, `row_number`, field_code, previous_value, "
            + "proposed_value, previous_evidence_id, basis, confirmed_by, confirmed_at) VALUES (#{scopeId}, #{batchId}, #{rowNumber}, #{field}, "
            + "#{previousValue}, #{proposedValue}, #{previousEvidenceId}, #{basis}, #{confirmedBy}, #{confirmedAt})")
    int insertChange(FieldChange change);

    @Select("SELECT c.scope_id AS scopeId, c.batch_id AS batchId, c.`row_number` AS rowNumber, c.field_code AS field, "
            + "c.previous_value AS previousValue, c.proposed_value AS proposedValue, c.previous_evidence_id AS previousEvidenceId, "
            + "r.original_url IS NOT NULL AS hasUrl, r.provenance IS NOT NULL AS hasProvenance, "
            + "e.original_url IS NOT NULL AS previousHasUrl, e.provenance IS NOT NULL AS previousHasProvenance, "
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
        public boolean hasUrl;
        public boolean hasProvenance;
        public boolean previousHasUrl;
        public boolean previousHasProvenance;
        public String basis;
        public Long confirmedBy;
        public LocalDateTime confirmedAt;
    }

    final class Batch {
        public long id;
        public long scopeId;
        public long uploadedBy;
        public byte[] fileDigest;
        public int sheetIndex;
        public String fileName;
        public LocalDateTime processedAt;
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
        public String missingAnalysisFields;
        public String issues;
    }
}
