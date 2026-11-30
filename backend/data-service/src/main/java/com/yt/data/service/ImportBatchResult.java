package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper.Batch;

public final class ImportBatchResult {
    public final Batch batch;
    public final int insertCount;
    public final int errorRows;

    ImportBatchResult(Batch batch, int insertCount, int errorRows) {
        this.batch = batch;
        this.insertCount = insertCount;
        this.errorRows = errorRows;
    }
}
