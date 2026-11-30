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

    @Select("SELECT " + BATCH_COLUMNS + " FROM import_batch WHERE scope_id = #{scopeId} AND file_digest = #{digest} "
            + "AND status = 'COMMITTED'")
    Optional<Batch> findCommittedByDigest(@Param("scopeId") long scopeId, @Param("digest") byte[] digest);

    @Update("UPDATE import_row SET publication_id = #{publicationId} WHERE scope_id = #{scopeId} "
            + "AND batch_id = #{batchId} AND `row_number` = #{rowNumber} AND action = 'INSERT' AND publication_id IS NULL")
    int linkPublishedRow(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
                         @Param("rowNumber") int rowNumber, @Param("publicationId") long publicationId);

    @Update("UPDATE import_batch SET status = 'COMMITTED', completed_at = #{completedAt} "
            + "WHERE scope_id = #{scopeId} AND id = #{batchId} AND status = 'READY' AND revision = #{revision}")
    int commitBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId,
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
