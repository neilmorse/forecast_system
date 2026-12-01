package com.yt.data.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface ConfirmationMapper {
    @Update("UPDATE import_field_change SET basis=NULL, confirmed_by=NULL, confirmed_at=NULL "
            + "WHERE scope_id=#{scopeId} AND batch_id=#{batchId} AND confirmed_by IS NOT NULL")
    int clear(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Update("UPDATE import_field_change SET basis=#{basis}, confirmed_by=#{confirmedBy}, confirmed_at=#{confirmedAt} "
            + "WHERE scope_id=#{scopeId} AND batch_id=#{batchId} AND `row_number`=#{rowNumber} AND field_code=#{field}")
    int confirm(@Param("scopeId") long scopeId, @Param("batchId") long batchId, @Param("rowNumber") int rowNumber,
                @Param("field") String field, @Param("basis") String basis, @Param("confirmedBy") long confirmedBy,
                @Param("confirmedAt") LocalDateTime confirmedAt);

    // Implements: [AC-21] [AC-22]. The caller holds both the scope and batch locks.
    @Update("UPDATE import_batch SET status=#{status}, revision=revision+1 WHERE scope_id=#{scopeId} AND id=#{batchId} "
            + "AND revision=#{revision} AND status IN ('READY','REVIEW_REQUIRED')")
    int revise(@Param("scopeId") long scopeId, @Param("batchId") long batchId, @Param("revision") long revision,
               @Param("status") String status);
}
