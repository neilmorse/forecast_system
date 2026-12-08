package com.yt.data.mapper;

import com.yt.data.parse.ImportTemplate.MatchMethod;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ColumnMappingMapper {
    // Implements: [REQ-02] [AC-24] [AC-27]. Source positions distinguish repeated headers.
    @Select("SELECT source_index AS sourceIndex, source_name AS sourceName, target_field AS targetField, "
            + "match_method AS matchMethod, confirmed, identity_basis AS identityBasis, samples FROM import_column_mapping "
            + "WHERE scope_id=#{scopeId} AND batch_id=#{batchId} ORDER BY source_index")
    List<StoredColumn> findColumns(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    // Implements: [AC-24] [AC-27]. Reparse refreshes source-tagged samples under current field permissions.
    @Update("UPDATE import_column_mapping SET samples=#{samples} WHERE scope_id=#{scopeId} AND batch_id=#{batchId} "
            + "AND source_index=#{sourceIndex}")
    int updateSamples(@Param("scopeId") long scopeId, @Param("batchId") long batchId, @Param("sourceIndex") int sourceIndex,
                      @Param("samples") String samples);

    @Update("UPDATE import_column_mapping SET target_field=#{column.targetField}, match_method=#{column.matchMethod}, "
            + "confirmed=1, identity_basis=#{column.identityBasis}, samples=#{column.samples} "
            + "WHERE scope_id=#{scopeId} AND batch_id=#{batchId} AND source_index=#{column.sourceIndex}")
    int confirmColumn(@Param("scopeId") long scopeId, @Param("batchId") long batchId, @Param("column") StoredColumn column);

    @Update("UPDATE import_batch SET status='PENDING_VALIDATION', revision=revision+1, processed_at=#{processedAt} "
            + "WHERE scope_id=#{scopeId} AND id=#{batchId} AND revision=#{revision} "
            + "AND status IN ('MAPPING_REQUIRED','PENDING_VALIDATION','READY','REVIEW_REQUIRED')")
    int revise(@Param("scopeId") long scopeId, @Param("batchId") long batchId, @Param("revision") long revision,
               @Param("processedAt") LocalDateTime processedAt);

    final class StoredColumn {
        public int sourceIndex;
        public String sourceName;
        public String targetField;
        public MatchMethod matchMethod;
        public boolean confirmed;
        public String identityBasis;
        public String samples;
    }
}
