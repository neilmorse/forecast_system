package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.config.ImportRequestLog;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ImportBatchVisibility {
    private static final TypeReference<Map<String, String>> FIELDS =
            new TypeReference<Map<String, String>>() { };
    private static final TypeReference<List<String>> MISSING_ANALYSIS_FIELDS = new TypeReference<List<String>>() { };
    private static final TypeReference<List<Issue>> ISSUES = new TypeReference<List<Issue>>() { };
    private final ImportBatchMapper batches;
    private final SourcePolicyMapper sourcePolicies;
    private final SourcePolicy sourcePolicy;
    private final ObjectMapper json;
    private final PublicationQueryService publicationQueries;

    public ImportBatchVisibility(ImportBatchMapper batches, SourcePolicyMapper sourcePolicies, SourcePolicy sourcePolicy,
                                 ObjectMapper json, PublicationQueryService publicationQueries) {
        this.batches = batches;
        this.sourcePolicies = sourcePolicies;
        this.sourcePolicy = sourcePolicy;
        this.json = json;
        this.publicationQueries = publicationQueries;
    }

    // Implements: [INV-01] [AC-18] [AC-24] [AC-25]. The caller checks the current role and scope.
    @Transactional(readOnly = true)
    public Optional<BatchProjection> find(long scopeId, long batchId, String subject) {
        Optional<BatchProjection> visible = batches.findBatch(scopeId, batchId).flatMap(batch -> project(batch, policies(scopeId), subject));
        // Implements: [AC-24] [AC-25] [ARCH-09].
        visible.ifPresent(batch -> ImportRequestLog.batch(batch.summary.batch.id, batch.rows.size()));
        return visible;
    }

    // Implements: [AC-24] [AC-25]. Superseded preview rows cannot grant access to the current mapping.
    boolean canReadMapping(Batch batch, long actor, Map<Long, DisplayPolicy> policies) {
        return project(batch, policies, Long.toString(actor)).isPresent();
    }

    Map<Long, DisplayPolicy> policies(long scopeId) {
        Map<Long, DisplayPolicy> bySource = new HashMap<>();
        for (DisplayPolicy policy : sourcePolicies.findDisplayPolicies(scopeId)) {
            bySource.put(policy.sourceId, policy);
        }
        return bySource;
    }

    // Implements: [AC-24] [AC-25] [AC-31]. A superseded preview grants neither access nor row counts.
    Optional<BatchProjection> project(Batch batch, Map<Long, DisplayPolicy> policies, String subject) {
        if ("MAPPING_REQUIRED".equals(batch.status) || "PENDING_VALIDATION".equals(batch.status)) {
            return Long.toString(batch.uploadedBy).equals(subject)
                    ? Optional.of(new BatchProjection(batch, Collections.emptyList(), Collections.emptyList()))
                    : Optional.empty();
        }
        return project(batch, batches.findRows(batch.scopeId, batch.id), policies);
    }

    Optional<BatchProjection> project(Batch batch, List<Row> stored, Map<Long, DisplayPolicy> policies) {
        if (stored.isEmpty() && "REJECTED".equals(batch.status)) {
            List<Issue> fileIssues = read(batch.issues, ISSUES);
            if (!fileIssues.isEmpty()) {
                return Optional.of(new BatchProjection(batch, Collections.emptyList(), fileIssues));
            }
        }
        List<RowProjection> visible = new ArrayList<>();
        Map<Integer, List<FieldChange>> changes = stored.stream().anyMatch(row -> "UPDATE".equals(row.action))
                ? batches.findChanges(batch.scopeId, batch.id).stream().collect(Collectors.groupingBy(change -> change.rowNumber))
                : Collections.emptyMap();
        for (Row row : stored) {
            projectRow(row, policies.get(row.sourceId), policies, changes.getOrDefault(row.rowNumber, Collections.emptyList()))
                    .ifPresent(visible::add);
        }
        return visible.isEmpty() ? Optional.empty()
                : Optional.of(new BatchProjection(batch, visible, Collections.emptyList()));
    }

    private Optional<RowProjection> projectRow(Row row, DisplayPolicy policy, Map<Long, DisplayPolicy> policies,
                                                List<FieldChange> changes) {
        if (row.sourceId == null && row.sourceMissing) {
            List<Issue> issues = rowIssues(row);
            return issues.isEmpty() ? Optional.empty() : Optional.of(new RowProjection(row.rowNumber, null, null,
                    Collections.emptyMap(), Collections.emptyList(), Collections.emptyList(), Collections.emptyList(), issues));
        }
        if (policy == null) {
            return Optional.empty();
        }
        Set<String> allowed = sourcePolicy.displayFields(policy.sourceId, policy.displayFields);
        Map<String, String> fields = new LinkedHashMap<>();
        read(row.fields, FIELDS).forEach((field, value) -> putAllowed(fields, allowed, field, value));
        Map<String, String> source = new LinkedHashMap<>();
        putAllowed(source, allowed, "sourceChannel", policy.sourceChannel);
        putAllowed(source, allowed, "obtainedAt", row.obtainedAt == null ? null : row.obtainedAt.toInstant(ZoneOffset.UTC).toString());
        putAllowed(source, allowed, "sourcePublicationNumber", row.sourcePublicationNumber);
        putAllowed(source, allowed, "originalUrl", row.originalUrl);
        putAllowed(source, allowed, "provenance", row.provenance);

        boolean visibleContent = !fields.isEmpty() || !source.isEmpty();
        List<Issue> issues = rowIssues(row).stream()
                .filter(issue -> issue.field == null ? visibleContent : allowed.contains(issue.field))
                .collect(Collectors.toList());
        if (!visibleContent && issues.isEmpty()) {
            return Optional.empty();
        }
        Long publicationId = fields.isEmpty() ? null : row.publicationId;
        String action = row.action;
        // Implements: [INV-01] [AC-25]. The new row's source cannot authorize an existing publication.
        if (row.publicationId != null && !"INSERT".equals(action)
                && !publicationQueries.isVisible(row.scopeId, row.publicationId, policies)) {
            publicationId = null;
            action = null;
        }
        if (visibleContent) {
            for (String unknownField : new String[] {"headcount", "publishedOn"}) {
                if (allowed.contains(unknownField)) {
                    fields.putIfAbsent(unknownField, null);
                }
            }
        }
        List<Map<String, String>> sources = source.isEmpty() ? Collections.emptyList() : Collections.singletonList(source);
        // Implements: [AC-21] [AC-24] [AC-25]. Never expose either value or the basis through another source's grant.
        List<FieldChangeProjection> visibleChanges = action == null ? Collections.emptyList() : changes.stream()
                .filter(change -> sourcePolicy.canDisplayChange(change, policies))
                .map(change -> new FieldChangeProjection(change, sourcePolicy.canDisplayBasis(change, policies)))
                .collect(Collectors.toList());
        // Implements: [AC-24] [AC-29]. SQL NULL identifies an unassessed row from before migration.
        List<String> missing = Collections.emptyList();
        if (row.missingAnalysisFields != null) {
            Set<String> retained = sourcePolicy.retainFields(policy.sourceId, policy.retainFields);
            missing = read(row.missingAnalysisFields, MISSING_ANALYSIS_FIELDS).stream()
                    .filter(field -> allowed.contains(field) && retained.contains(field)).collect(Collectors.toList());
        }
        return Optional.of(new RowProjection(row.rowNumber, action, publicationId, fields, sources, visibleChanges, missing, issues));
    }

    List<Issue> rowIssues(Row row) {
        List<Issue> issues = read(row.issues, ISSUES);
        issues.forEach(issue -> issue.rowNumber = row.rowNumber);
        return issues;
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("导入批次的受控数据无效", failure);
        }
    }

    private static void putAllowed(Map<String, String> projected, Set<String> allowed, String field, String value) {
        if (value != null && allowed.contains(field)) {
            projected.put(field, value);
        }
    }

    public static final class BatchProjection {
        public final BatchSummary summary;
        public final List<RowProjection> rows;
        public final List<Issue> issues;

        private BatchProjection(Batch batch, List<RowProjection> rows, List<Issue> issues) {
            this.summary = new BatchSummary(batch, rows);
            this.rows = rows;
            this.issues = issues;
        }
    }

    public static final class BatchSummary {
        public final Batch batch;
        public final int insert;
        public final int update;
        public final int skip;
        public final int warningRows;
        public final int errorRows;

        public static BatchSummary awaitingMapping(Batch created) {
            return new BatchSummary(created, Collections.emptyList());
        }

        public String getFileName() {
            return SourcePolicy.approvedBasename(batch.fileName);
        }

        public LocalDateTime getProcessedAt() {
            if (batch.completedAt != null) {
                return batch.completedAt;
            }
            return batch.processedAt == null ? batch.createdAt : batch.processedAt;
        }

        private BatchSummary(Batch batch, List<RowProjection> rows) {
            this.batch = batch;
            boolean rejected = "REJECTED".equals(batch.status);
            this.insert = rejected ? 0 : countAction(rows, "INSERT");
            this.update = rejected ? 0 : countAction(rows, "UPDATE");
            this.skip = rejected ? 0 : countAction(rows, "SKIP");
            this.warningRows = (int) rows.stream().filter(row -> !row.warnings.isEmpty()).count();
            this.errorRows = (int) rows.stream().filter(row -> !row.issues.isEmpty()).count();
        }

        private static int countAction(List<RowProjection> rows, String action) {
            return (int) rows.stream().filter(row -> action.equals(row.action)).count();
        }
    }

    public static final class RowProjection {
        public final int rowNumber;
        public final String action;
        public final Long publicationId;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;
        public final List<FieldChangeProjection> changes;
        public final List<String> missingAnalysisFields;
        public final List<Issue> warnings;
        public final List<Issue> issues;

        private RowProjection(int rowNumber, String action, Long publicationId, Map<String, String> fields,
                              List<Map<String, String>> sources, List<FieldChangeProjection> changes,
                              List<String> missingAnalysisFields, List<Issue> issues) {
            this.rowNumber = rowNumber;
            this.action = action;
            this.publicationId = publicationId;
            this.fields = fields;
            this.sources = sources;
            this.changes = changes;
            this.missingAnalysisFields = missingAnalysisFields;
            this.warnings = issues.stream().filter(issue -> "WARNING".equals(issue.severity)).collect(Collectors.toList());
            this.issues = issues.stream().filter(issue -> !"WARNING".equals(issue.severity)).collect(Collectors.toList());
        }
    }

    public static final class FieldChangeProjection {
        public final String field;
        public final String previousValue;
        public final String proposedValue;
        public final ConfirmationProjection confirmation;

        private FieldChangeProjection(FieldChange change, boolean displayBasis) {
            this.field = change.field;
            this.previousValue = change.previousValue;
            this.proposedValue = change.proposedValue;
            this.confirmation = displayBasis && change.confirmedBy != null && !SourcePolicy.containsContactLine(change.basis)
                    ? new ConfirmationProjection(change) : null;
        }
    }

    public static final class ConfirmationProjection {
        public final String basis;
        public final Long confirmedBy;
        public final LocalDateTime confirmedAt;

        private ConfirmationProjection(FieldChange change) {
            this.basis = change.basis;
            this.confirmedBy = change.confirmedBy;
            this.confirmedAt = change.confirmedAt;
        }
    }

    public static final class Issue {
        public String severity;
        public String code;
        public Integer rowNumber;
        public String field;
        public String message;
    }
}
