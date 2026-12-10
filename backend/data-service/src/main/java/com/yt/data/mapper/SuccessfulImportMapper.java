package com.yt.data.mapper;

import com.yt.data.mapper.ImportBatchMapper.Batch;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Optional;

@Mapper
public interface SuccessfulImportMapper {
    // Implements: [AC-19] [INV-07]. Use the original batch recorded by the unique success key.
    @Select("SELECT " + ImportBatchMapper.BATCH_COLUMNS + " FROM import_batch WHERE scope_id=#{scopeId} AND id="
            + "(SELECT batch_id FROM successful_import WHERE scope_id=#{scopeId} AND file_digest=#{digest} AND sheet_index=#{sheetIndex})")
    Optional<Batch> find(@Param("scopeId") long scopeId, @Param("digest") byte[] digest, @Param("sheetIndex") int sheetIndex);

    @Insert("INSERT INTO successful_import (scope_id, file_digest, sheet_index, batch_id) VALUES (#{scopeId}, #{fileDigest}, #{sheetIndex}, #{id})")
    int insert(Batch batch);
}
