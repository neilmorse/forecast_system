package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.controller.ApiExceptionHandler.ImportRejected;
import com.yt.data.controller.ApiExceptionHandler.SubmitConflict;
import com.yt.data.controller.ImportDtoMapper.BatchView;
import com.yt.data.service.ImportBatchResult;
import com.yt.data.service.ImportBatchVisibility;
import com.yt.data.service.ImportBatchVisibility.BatchProjection;
import com.yt.data.service.ImportPreviewService;
import com.yt.data.service.ImportSubmitService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

import static com.yt.data.service.ImportSubmitService.BATCH_REVISION_CONFLICT;
import static com.yt.data.service.ImportSubmitService.PREVIEW_STALE;

@RestController
@RequestMapping("/api/scopes/{scopeId}/import-batches")
public class ImportWriteController {
    private final ImportPreviewService previews;
    private final ImportSubmitService submissions;
    private final ImportBatchVisibility visibility;
    private final ImportDtoMapper dto;

    public ImportWriteController(ImportPreviewService previews, ImportSubmitService submissions,
                                 ImportBatchVisibility visibility, ImportDtoMapper dto) {
        this.previews = previews;
        this.submissions = submissions;
        this.visibility = visibility;
        this.dto = dto;
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-19] [AC-25]
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<BatchView> upload(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                            @RequestPart("file") MultipartFile file) throws IOException {
        requirePositive(scopeId);
        String filename = file.getOriginalFilename();
        if (file.isEmpty() || filename == null || filename.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        ImportBatchResult result;
        try (InputStream contents = file.getInputStream()) {
            result = previews.preview(jwt, scopeId, filename, contents);
        }
        Optional<BatchProjection> visible = visibility.find(scopeId, result.batch.id);
        if ("REJECTED".equals(result.batch.status)) {
            throw new ImportRejected(visible);
        }
        HttpStatus status = "COMMITTED".equals(result.batch.status) ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(dto.toBatch(requireVisible(visible).summary));
    }

    // Implements: [REQ-01] [REQ-02] [AC-19] [AC-22] [AC-23] [AC-25] [AC-26].
    @PostMapping(path = "/{batchId}/submit", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BatchView submit(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                            @PathVariable long batchId, @RequestBody JsonNode request) {
        requirePositive(scopeId);
        requirePositive(batchId);
        long revision = readRevision(request);
        ImportBatchResult result;
        try {
            result = submissions.submit(jwt, scopeId, batchId, revision);
        } catch (ResponseStatusException failure) {
            if (failure.getStatus() == HttpStatus.UNPROCESSABLE_ENTITY) {
                throw new ImportRejected(Optional.of(visibleSubmittedBatch(scopeId, batchId)));
            }
            if (failure.getStatus() == HttpStatus.CONFLICT
                    && (PREVIEW_STALE.equals(failure.getReason()) || BATCH_REVISION_CONFLICT.equals(failure.getReason()))) {
                throw new SubmitConflict(failure.getReason(), visibleSubmittedBatch(scopeId, batchId));
            }
            throw failure;
        }
        BatchProjection projected = visibleSubmittedBatch(scopeId, result.batch.id);
        if ("REJECTED".equals(result.batch.status)) {
            throw new ImportRejected(Optional.of(projected));
        }
        return dto.toBatch(projected.summary);
    }

    private BatchProjection visibleSubmittedBatch(long scopeId, long batchId) {
        return visibility.find(scopeId, batchId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private static BatchProjection requireVisible(Optional<BatchProjection> visible) {
        return visible.orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static long readRevision(JsonNode request) {
        if (!request.isObject() || request.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return readRevisionValue(request.path("revision"));
    }

    static long readRevisionValue(JsonNode value) {
        if (!value.isTextual() || !value.textValue().matches("[0-9]+")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        try {
            return requirePositive(Long.parseLong(value.textValue()));
        } catch (NumberFormatException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    static long requirePositive(long number) {
        if (number <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        return number;
    }
}
