package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.SuccessfulImportMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

@Component
final class SuccessfulImports {
    private final SuccessfulImportMapper successful;
    private final ImportBatchMapper batches;
    private final ImportBatchVisibility visibility;
    private final SourcePolicy sourcePolicy;

    SuccessfulImports(SuccessfulImportMapper successful, ImportBatchMapper batches, ImportBatchVisibility visibility,
                      SourcePolicy sourcePolicy) {
        this.successful = successful;
        this.batches = batches;
        this.visibility = visibility;
        this.sourcePolicy = sourcePolicy;
    }

    // Implements: [AC-19] [AC-25] [INV-07]. Caller holds the scope lock and has rechecked the current action.
    Optional<ImportBatchResult> find(long scopeId, byte[] digest, int sheetIndex) {
        return successful.find(scopeId, digest, sheetIndex).map(original -> {
            if (!"COMMITTED".equals(original.status)) {
                throw new IllegalStateException("成功文件关联的导入批次未生效");
            }
            List<Row> rows = batches.findRows(scopeId, original.id);
            rows.forEach(sourcePolicy::checkRetainedRow);
            visibility.project(original, rows, visibility.policies(scopeId))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问"));
            return new ImportBatchResult(original, (int) rows.stream().filter(row -> "INSERT".equals(row.action)).count(), 0);
        });
    }

    void record(Batch batch) {
        ImportPreviewService.requireOne(successful.insert(batch), "登记成功导入文件");
    }
}
