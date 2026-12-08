package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportBatchVisibility.BatchProjection;
import com.yt.data.service.ImportBatchVisibility.BatchSummary;
import com.yt.data.service.ImportBatchVisibility.RowProjection;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;

@Service
public class ImportQueryService {
    public static final int MAX_PAGE_SIZE = 100;
    private final AuthorizationClient authorization;
    private final ImportBatchMapper batches;
    private final ImportBatchVisibility visibility;

    public ImportQueryService(AuthorizationClient authorization, ImportBatchMapper batches, ImportBatchVisibility visibility) {
        this.authorization = authorization;
        this.batches = batches;
        this.visibility = visibility;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-02] [AC-24] [AC-25]
    @Transactional(readOnly = true)
    public Page<BatchSummary> list(Jwt jwt, long scopeId, int page, int size) {
        requirePage(page, size);
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        Map<Long, DisplayPolicy> policies = visibility.policies(scopeId);
        List<BatchSummary> visible = new ArrayList<>();
        for (Batch batch : batches.findBatches(scopeId)) {
            visibility.project(batch, policies, jwt.getSubject()).ifPresent(projected -> visible.add(projected.summary));
        }
        visible.sort(Comparator.comparing((BatchSummary summary) -> summary.batch.createdAt)
                .thenComparingLong(summary -> summary.batch.id).reversed());
        return page(visible, page, size);
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-25]
    @Transactional(readOnly = true)
    public BatchSummary detail(Jwt jwt, long scopeId, long batchId) {
        return requireBatch(jwt, scopeId, batchId).summary;
    }

    // Implements: [REQ-02] [INV-01] [AC-18] [AC-24] [AC-25]
    @Transactional(readOnly = true)
    public Page<RowProjection> rows(Jwt jwt, long scopeId, long batchId, int page, int size) {
        requirePage(page, size);
        return page(requireBatch(jwt, scopeId, batchId).rows, page, size);
    }

    private BatchProjection requireBatch(Jwt jwt, long scopeId, long batchId) {
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        return visibility.find(scopeId, batchId, jwt.getSubject()).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    static void requirePage(int page, int size) {
        if (page < 1 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    static <T> Page<T> page(List<T> visible, int number, int size) {
        long offset = (number - 1L) * size;
        List<T> items = offset >= visible.size() ? Collections.emptyList()
                : visible.subList((int) offset, (int) Math.min(offset + size, visible.size()));
        return new Page<>(items, number, size, visible.size());
    }

    public static final class Page<T> {
        public final List<T> items;
        public final int page;
        public final int size;
        public final long total;

        private Page(List<T> items, int page, int size, long total) {
            this.items = items;
            this.page = page;
            this.size = size;
            this.total = total;
        }

        public <R> Page<R> map(Function<T, R> mapper) {
            return new Page<>(items.stream().map(mapper).collect(Collectors.toList()), page, size, total);
        }
    }
}
