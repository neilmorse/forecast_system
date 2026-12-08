package com.yt.data.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.yt.data.service.ImportBatchVisibility.BatchSummary;
import com.yt.data.service.ImportBatchVisibility.ConfirmationProjection;
import com.yt.data.service.ImportBatchVisibility.FieldChangeProjection;
import com.yt.data.service.ImportBatchVisibility.Issue;
import com.yt.data.service.ImportBatchVisibility.RowProjection;
import com.yt.data.service.MappingService.BatchMapping;
import com.yt.data.service.MappingService.Column;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

// Implements: [REQ-02] [AC-02] [AC-18] [AC-25]. Map only the public contract.
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ImportDtoMapper {
    @Mapping(target = "id", source = "batch.id")
    @Mapping(target = "scopeId", source = "batch.scopeId")
    @Mapping(target = "status", source = "batch.status")
    @Mapping(target = "revision", source = "batch.revision")
    @Mapping(target = "createdAt", source = "batch.createdAt")
    @Mapping(target = "completedAt", source = "batch.completedAt")
    @Mapping(target = "counts", source = ".")
    BatchView toBatch(BatchSummary summary);

    MappingView toMapping(BatchMapping mapping);

    final class MappingView {
        public final String batchId;
        public final String revision;
        public final List<Column> columns;

        public MappingView(String batchId, String revision, List<Column> columns) {
            this.batchId = batchId;
            this.revision = revision;
            this.columns = columns;
        }
    }

    CountsView toCounts(BatchSummary summary);

    RowView toRow(RowProjection projection);

    FieldChangeView toChange(FieldChangeProjection change);

    ConfirmationView toConfirmation(ConfirmationProjection confirmation);

    @Mapping(target = "sourceIndex", ignore = true)
    IssueView toIssue(Issue issue);

    ErrorResponse toError(String code, String message, String requestId, String batchId, List<Issue> issues);

    default String toUtc(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC).toString();
    }

    final class BatchView {
        public final String id;
        public final String scopeId;
        public final String status;
        public final String revision;
        public final String fileName;
        public final String processedAt;
        public final String createdAt;
        public final String completedAt;
        public final CountsView counts;

        public BatchView(String id, String scopeId, String status, String revision, String fileName, String processedAt,
                         String createdAt, String completedAt, CountsView counts) {
            this.id = id;
            this.scopeId = scopeId;
            this.status = status;
            this.revision = revision;
            this.fileName = fileName;
            this.processedAt = processedAt;
            this.createdAt = createdAt;
            this.completedAt = completedAt;
            this.counts = counts;
        }
    }

    final class CountsView {
        public final int insert;
        public final int update;
        public final int skip;
        public final int warningRows;
        public final int errorRows;

        public CountsView(int insert, int update, int skip, int warningRows, int errorRows) {
            this.insert = insert;
            this.update = update;
            this.skip = skip;
            this.warningRows = warningRows;
            this.errorRows = errorRows;
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    final class IssueView {
        public final String code;
        public final Integer rowNumber;
        public final Integer sourceIndex;
        public final String field;
        public final String message;

        public IssueView(String code, Integer rowNumber, Integer sourceIndex, String field, String message) {
            this.code = code;
            this.rowNumber = rowNumber;
            this.sourceIndex = sourceIndex;
            this.field = field;
            this.message = message;
        }
    }

    final class RowView {
        public final int rowNumber;
        public final String action;
        public final String publicationId;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;
        public final List<FieldChangeView> changes;
        public final List<String> missingAnalysisFields;
        public final List<IssueView> warnings;
        public final List<IssueView> issues;

        public RowView(int rowNumber, String action, String publicationId, Map<String, String> fields,
                       List<Map<String, String>> sources, List<FieldChangeView> changes, List<String> missingAnalysisFields,
                       List<IssueView> warnings, List<IssueView> issues) {
            this.rowNumber = rowNumber;
            this.action = action;
            this.publicationId = publicationId;
            this.fields = fields;
            this.sources = sources;
            this.changes = changes;
            this.missingAnalysisFields = missingAnalysisFields;
            this.warnings = warnings;
            this.issues = issues;
        }
    }

    final class FieldChangeView {
        public final String field;
        public final String previousValue;
        public final String proposedValue;
        public final ConfirmationView confirmation;

        public FieldChangeView(String field, String previousValue, String proposedValue, ConfirmationView confirmation) {
            this.field = field;
            this.previousValue = previousValue;
            this.proposedValue = proposedValue;
            this.confirmation = confirmation;
        }
    }

    final class ConfirmationView {
        public final String basis;
        public final String confirmedBy;
        public final String confirmedAt;

        public ConfirmationView(String basis, String confirmedBy, String confirmedAt) {
            this.basis = basis;
            this.confirmedBy = confirmedBy;
            this.confirmedAt = confirmedAt;
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    final class ErrorResponse {
        public final String code;
        public final String message;
        public final String requestId;
        public final String batchId;
        public final List<IssueView> issues;

        public ErrorResponse(String code, String message, String requestId, String batchId, List<IssueView> issues) {
            this.code = code;
            this.message = message;
            this.requestId = requestId;
            this.batchId = batchId;
            this.issues = issues;
        }
    }
}
