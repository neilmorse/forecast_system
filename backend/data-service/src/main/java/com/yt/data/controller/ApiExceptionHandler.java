package com.yt.data.controller;

import com.yt.data.controller.ImportDtoMapper.ErrorResponse;
import com.yt.data.controller.ImportDtoMapper.IssueView;
import com.yt.data.service.ColumnSelection.DuplicateTargetMapping;
import com.yt.data.service.ConfirmationService.RestrictedBasis;
import com.yt.data.service.ImportRowValidator.MissingRequiredMapping;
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

import static com.yt.data.service.ModelAnalysisService.NO_MODEL_INPUT;
import static com.yt.data.service.ImportQueryService.MAX_PAGE_SIZE;
import static com.yt.data.service.ImportSubmitService.BATCH_REVISION_CONFLICT;
import static com.yt.data.service.ImportSubmitService.PREVIEW_STALE;
import static com.yt.data.service.ImportSubmitService.PREVIEW_REQUIRED;
import static com.yt.data.service.ImportPreviewService.FILE_MISMATCH;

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
                    .filter(issue -> rejected.includeRowErrors || "UNCONFIRMED_UPDATE".equals(issue.code)
                            || "DUPLICATE_CONTENT_CONFLICT".equals(issue.code))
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

    // Implements: [REQ-02] [AC-27]. Only validated target codes and positions leave the service.
    @ExceptionHandler(MappingConflict.class)
    ResponseEntity<ErrorResponse> mappingConflict(MappingConflict failure) {
        DuplicateTargetMapping duplicate = failure.duplicate;
        List<IssueView> issues = duplicate.issues.stream().map(issue -> new IssueView(duplicate.code, null,
                issue.sourceIndex, issue.field, "第 " + issue.sourceIndex + " 列的目标字段重复")).collect(Collectors.toList());
        return ResponseEntity.unprocessableEntity().body(new ErrorResponse(duplicate.code, duplicate.getMessage(),
                requestId(), Long.toString(failure.batchId), issues));
    }

    // Implements: [AC-28]. A missing target applies to the batch, including either provenance alternative.
    @ExceptionHandler(MissingMapping.class)
    ResponseEntity<ErrorResponse> missingMapping(MissingMapping error) {
        List<IssueView> issues = error.missing.issues.stream().flatMap(issue -> issue.getFields().stream()
                .map(field -> new IssueView(issue.getCode(), null, null, field, issue.getMessage())))
                .collect(Collectors.toList());
        return ResponseEntity.unprocessableEntity().body(new ErrorResponse("MISSING_REQUIRED_MAPPING",
                error.missing.getMessage(), requestId(), Long.toString(error.batchId), issues));
    }

    @ExceptionHandler(RestrictedBasis.class)
    ResponseEntity<ErrorResponse> restrictedBasis(RestrictedBasis failure) {
        String code = HttpStatus.UNPROCESSABLE_ENTITY.name();
        IssueView issue = new IssueView(code, failure.rowNumber, null, failure.field, failure.getMessage());
        return ResponseEntity.unprocessableEntity().body(new ErrorResponse(code, failure.getMessage(),
                requestId(), null, Collections.singletonList(issue)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ErrorResponse> responseStatus(ResponseStatusException failure) {
        HttpStatus status = failure.getStatus();
        String code = failure.getReason();
        if (status == HttpStatus.FORBIDDEN && NO_MODEL_INPUT.equals(code)) {
            return ResponseEntity.status(status).body(new ErrorResponse(status.name(),
                    "没有获准用于技能分析的岗位文本，请核对正文映射和来源的模型使用权限。", requestId(), null, Collections.emptyList()));
        }
        if (status == HttpStatus.CONFLICT && (BATCH_REVISION_CONFLICT.equals(code)
                || PREVIEW_REQUIRED.equals(code) || FILE_MISMATCH.equals(code))) {
            return conflict(code, null);
        }
        return error(status);
    }

    private ResponseEntity<ErrorResponse> conflict(String code, String batchId) {
        String message;
        switch (code) {
            case FILE_MISMATCH: message = "文件摘要不符，请重选原文件"; break;
            case PREVIEW_REQUIRED: message = "请先保存映射并生成预览"; break;
            case PREVIEW_STALE: message = "预览已过期，请重新预览并核对"; break;
            default: message = "批次修订号已变化，请刷新后重试";
        }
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

    static final class MissingMapping extends RuntimeException {
        private final long batchId;
        private final MissingRequiredMapping missing;

        MissingMapping(long batchId, MissingRequiredMapping missing) {
            super(missing);
            this.batchId = batchId;
            this.missing = missing;
        }
    }

    static final class MappingConflict extends RuntimeException {
        private final long batchId;
        private final DuplicateTargetMapping duplicate;

        MappingConflict(long batchId, DuplicateTargetMapping duplicate) {
            super(duplicate);
            this.batchId = batchId;
            this.duplicate = duplicate;
        }
    }

    static final class ImportRejected extends RuntimeException {
        private final Optional<BatchProjection> visible;

        private final boolean includeRowErrors;

        ImportRejected(Optional<BatchProjection> visible) {
            this(visible, false);
        }

        ImportRejected(Optional<BatchProjection> visible, boolean includeRowErrors) {
            this.visible = visible;
            this.includeRowErrors = includeRowErrors;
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
