package com.yt.data.controller;

import com.yt.data.controller.ImportDtoMapper.BatchView;
import com.yt.data.controller.ImportDtoMapper.RowView;
import com.yt.data.service.ImportQueryService;
import com.yt.data.service.ImportQueryService.Page;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.yt.data.controller.ImportWriteController.requirePositive;

@RestController
@RequestMapping("/api/scopes/{scopeId}/import-batches")
public class ImportQueryController {
    private final ImportQueryService queries;
    private final ImportDtoMapper dto;

    public ImportQueryController(ImportQueryService queries, ImportDtoMapper dto) {
        this.queries = queries;
        this.dto = dto;
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-24] [AC-25]
    @GetMapping
    public Page<BatchView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                @RequestParam int page, @RequestParam int size) {
        return queries.list(jwt, requirePositive(scopeId), page, size).map(dto::toBatch);
    }

    @GetMapping("/{batchId}")
    public BatchView detail(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId) {
        return dto.toBatch(queries.detail(jwt, requirePositive(scopeId), requirePositive(batchId)));
    }

    @GetMapping("/{batchId}/rows")
    public Page<RowView> rows(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId,
                              @RequestParam int page, @RequestParam int size) {
        return queries.rows(jwt, requirePositive(scopeId), requirePositive(batchId), page, size).map(dto::toRow);
    }
}
