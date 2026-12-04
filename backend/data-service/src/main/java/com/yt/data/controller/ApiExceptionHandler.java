package com.yt.data.controller;

import com.yt.data.controller.ImportDtoMapper.ErrorResponse;
import com.yt.data.service.ImportBatchVisibility.BatchProjection;
import com.yt.data.service.ImportBatchVisibility.Issue;
import com.yt.data.web.RequestId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.yt.data.service.ImportQueryService.MAX_PAGE_SIZE;
import static com.yt.data.service.ImportSubmitService.BATCH_REVISION_CONFLICT;
import static com.yt.data.service.ImportSubmitService.PREVIEW_STALE;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private final ImportDtoMapper dto;

    public ApiExceptionHandler(ImportDtoMapper dto) {
        this.dto = dto;
    }

    // Implements: [REQ-02] [AC-18] [AC-22] [AC-25] [AC-26]. Complete row diagnostics remain in the paged result.
    @ExceptionHandler(ImportRejected.class)
    ResponseEntity<ErrorResponse> rejected(ImportRejected rejected) {
        String batchId = rejected.visible.map(batch -> Long.toString(batch.summary.batch.id)).orElse(null);
        List<Issue> issues = rejected.visible.map(batch -> {
            if (!batch.issues.isEmpty()) {
                return batch.issues;
            }
            return batch.rows.stream().flatMap(row -> row.issues.stream())
                    .filter(issue -> "UNCONFIRMED_UPDATE".equals(issue.code) || "DUPLICATE_CONTENT_CONFLICT".equals(issue.code))
                    .limit(MAX_PAGE_SIZE).collect(Collectors.toList());
        }).orElse(Collections.emptyList());
        return ResponseEntity.unprocessableEntity().body(dto.toError(HttpStatus.UNPROCESSABLE_ENTITY.name(),
                "导入批次不可提交", requestId(), batchId, issues));
    }

    // Implements: [AC-23] [AC-25]. The controller supplies a batch projected under current source visibility.
    @ExceptionHandler(SubmitConflict.class)
    ResponseEntity<ErrorResponse> submitConflict(SubmitConflict failure) {
        return conflict(failure.code, Long.toString(failure.visible.summary.batch.id));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> responseStatus(ResponseStatusException failure) {
        HttpStatus status = failure.getStatus();
        if (status == HttpStatus.CONFLICT && BATCH_REVISION_CONFLICT.equals(failure.getReason())) {
            return conflict(BATCH_REVISION_CONFLICT, null);
        }
        return error(status);
    }

    private ResponseEntity<ErrorResponse> conflict(String code, String batchId) {
        String message = PREVIEW_STALE.equals(code) ? "预览已过期，请重新预览并核对" : "批次修订号已变化，请刷新后重试";
        return ResponseEntity.status(HttpStatus.CONFLICT).body(dto.toError(code, message, requestId(), batchId,
                Collections.emptyList()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MissingServletRequestPartException.class,
            MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            MultipartException.class})
    ResponseEntity<ErrorResponse> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> oversizedUpload() {
        return error(HttpStatus.PAYLOAD_TOO_LARGE);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorResponse> unsupportedMedia() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorResponse> unsupportedMethod() {
        return error(HttpStatus.METHOD_NOT_ALLOWED);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorResponse> unexpected(Exception failure) {
        String requestId = requestId();
        // Exception messages can include submitted values from SQL or framework binding.
        LOG.error("导入请求失败，requestId={}，异常类型={}", requestId, failure.getClass().getName());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(dto.toError("INTERNAL_SERVER_ERROR",
                "导入服务处理失败", requestId, null, Collections.emptyList()));
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status) {
        return ResponseEntity.status(status).body(dto.toError(status.name(), status.getReasonPhrase(),
                requestId(), null, Collections.emptyList()));
    }

    private static String requestId() {
        return RequestId.current();
    }

    static final class ImportRejected extends RuntimeException {
        private final Optional<BatchProjection> visible;

        ImportRejected(Optional<BatchProjection> visible) {
            this.visible = visible;
        }
    }

    static final class SubmitConflict extends RuntimeException {
        private final String code;
        private final BatchProjection visible;

        SubmitConflict(String code, BatchProjection visible) {
            this.code = code;
            this.visible = visible;
        }
    }
}
