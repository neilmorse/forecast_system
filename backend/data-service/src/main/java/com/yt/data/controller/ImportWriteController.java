package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.yt.data.config.ImportRequestLog;
import com.yt.data.controller.ApiExceptionHandler.ImportRejected;
import com.yt.data.controller.ApiExceptionHandler.SubmitConflict;
import com.yt.data.controller.ImportDtoMapper.BatchView;
import com.yt.data.service.ImportBatchResult;
import com.yt.data.service.ImportBatchVisibility;
import com.yt.data.service.ImportBatchVisibility.BatchProjection;
import com.yt.data.service.ImportBatchVisibility.BatchSummary;
import com.yt.data.service.ImportPreviewService;
import com.yt.data.service.ImportSubmitService;
import com.yt.data.service.ImportRowValidator.MissingRequiredMapping;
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
import org.springframework.web.bind.annotation.RequestParam;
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

    // Implements: [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-27]
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                            @RequestPart("file") MultipartFile file,
                                            @RequestParam(required = false) Integer sheetIndex) throws IOException {
        requirePositive(scopeId);
        String filename = file.getOriginalFilename();
        if (file.isEmpty() || filename == null || filename.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        ImportBatchResult result;
        try (InputStream contents = file.getInputStream()) {
            result = previews.upload(jwt, scopeId, filename, contents, sheetIndex);
        } catch (com.yt.data.parse.ExcelImportParser.SelectionRequired selection) {
            return ResponseEntity.ok(java.util.Collections.singletonMap("worksheets", selection.worksheets));
        }
        if ("MAPPING_REQUIRED".equals(result.batch.status)) {
            ImportRequestLog.batch(result.batch.id, 0);
            return ResponseEntity.status(HttpStatus.CREATED).body(dto.toBatch(BatchSummary.awaitingMapping(result.batch)));
        }
        Optional<BatchProjection> visible = visibility.find(scopeId, result.batch.id, jwt.getSubject());
        if ("REJECTED".equals(result.batch.status)) {
            throw new ImportRejected(visible);
        }
        return ResponseEntity.ok(dto.toBatch(requireVisible(visible).summary));
    }

    @PostMapping(path = "/{batchId}/mapping", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<java.util.List<String>> sourceHeaders(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
            @PathVariable long batchId, @RequestParam String revision, @RequestPart("file") MultipartFile file) throws IOException {
        String name = file.getOriginalFilename();
        if (file.isEmpty() || name == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        try (InputStream input = file.getInputStream()) {
            return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(
                    previews.sourceHeaders(jwt, requirePositive(scopeId), requirePositive(batchId),
                            readRevisionValue(TextNode.valueOf(revision)), name, input));
        }
    }

    // Implements: [AC-18] [AC-25] [AC-27] [AC-28] [AC-30]
    @PostMapping(path = "/{batchId}/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public BatchView preview(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId,
                             @RequestPart("file") MultipartFile file, @RequestParam("revision") String revision,
                             @RequestParam java.util.Map<String, String> parameters) throws IOException {
        requirePositive(scopeId);
        requirePositive(batchId);
        long current = readRevisionValue(TextNode.valueOf(revision));
        String name = file.getOriginalFilename();
        if (file.isEmpty() || name == null || name.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        ImportBatchResult result;
        try (InputStream contents = file.getInputStream()) {
            java.util.Map<String, String> defaults = new java.util.LinkedHashMap<>();
            for (String field : java.util.Arrays.asList("sourceChannel", "obtainedAt", "originalUrl", "provenance")) {
                String value = parameters.get(field);
                if (!com.yt.data.parse.ImportRow.isBlank(value)) defaults.put(field, value.trim());
            }
            result = previews.preview(jwt, scopeId, batchId, current, name, contents, defaults);
        } catch (MissingRequiredMapping missing) {
            throw new ApiExceptionHandler.MissingMapping(batchId, missing);
        }
        Optional<BatchProjection> visible = visibility.find(scopeId, batchId, jwt.getSubject());
        if ("REJECTED".equals(result.batch.status)) {
            throw new ImportRejected(visible, true);
        }
        return dto.toBatch(requireVisible(visible).summary);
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
                throw new ImportRejected(Optional.of(visibleSubmittedBatch(scopeId, batchId, jwt.getSubject())));
            }
            if (failure.getStatus() == HttpStatus.CONFLICT
                    && (PREVIEW_STALE.equals(failure.getReason()) || BATCH_REVISION_CONFLICT.equals(failure.getReason()))) {
                Optional<BatchProjection> visible = visibility.find(scopeId, batchId, jwt.getSubject());
                if (visible.isPresent()) {
                    throw new SubmitConflict(failure.getReason(), visible.get());
                }
            }
            throw failure;
        }
        BatchProjection projected = visibleSubmittedBatch(scopeId, result.batch.id, jwt.getSubject());
        if ("REJECTED".equals(result.batch.status)) {
            throw new ImportRejected(Optional.of(projected));
        }
        return dto.toBatch(projected.summary);
    }

    private BatchProjection visibleSubmittedBatch(long scopeId, long batchId, String subject) {
        return visibility.find(scopeId, batchId, subject).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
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
