package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.config.ImportRequestLog;
import com.yt.data.mapper.ColumnMappingMapper;
import com.yt.data.mapper.ColumnMappingMapper.StoredColumn;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.ImportRow;
import com.yt.data.parse.ImportTemplate;
import com.yt.data.parse.ImportTemplate.ColumnMapping;
import com.yt.data.parse.ImportTemplateException;
import com.yt.data.parse.UploadLimits;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ReviewPreview.PreparedRow;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static com.yt.data.security.AuthorizationClient.Action.PREVIEW;
import static com.yt.data.security.AuthorizationClient.Action.UPLOAD;

@Service
public class ImportPreviewService {
    public static final String FILE_MISMATCH = "FILE_MISMATCH";
    private final ColumnMappingMapper mappings;
    private final ImportBatchVisibility visibility;
    private final AuthorizationClient authorization;
    private final SourcePolicyMapper scopes;
    private final SourcePolicy sourcePolicy;
    private final ImportBatchMapper batches;
    private final ReviewPreview review;
    private final SuccessfulImports successful;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final CsvImportParser csv;
    private final ExcelImportParser excel;
    private final ImportRowValidator validator;
    private final UploadLimits uploadLimits;

    public ImportPreviewService(AuthorizationClient authorization, SourcePolicyMapper scopes, SourcePolicy sourcePolicy,
                                ImportBatchMapper batches, ReviewPreview review, SuccessfulImports successful,
                                PlatformTransactionManager transactions, ObjectMapper json,
                                CsvImportParser csv, ExcelImportParser excel, ImportRowValidator validator,
                                UploadLimits uploadLimits, ColumnMappingMapper mappings, ImportBatchVisibility visibility) {
        this.mappings = mappings;
        this.visibility = visibility;
        this.authorization = authorization;
        this.scopes = scopes;
        this.sourcePolicy = sourcePolicy;
        this.batches = batches;
        this.review = review;
        this.successful = successful;
        this.transaction = importTransaction(transactions);
        this.json = json;
        this.csv = csv;
        this.excel = excel;
        this.validator = validator;
        this.uploadLimits = uploadLimits;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [INV-07] [AC-02] [AC-18] [AC-24] [AC-25]
    public ImportBatchResult preview(Jwt jwt, long scopeId, String filename, InputStream input) throws IOException {
        long userId = userId(jwt);
        authorization.check(jwt, Long.toString(scopeId), UPLOAD);
        ParsedUpload parsed = parseUpload(filename, input, null, (bytes, isCsv, limit, result) ->
                isCsv ? csv.parse(bytes, limit) : excel.parse(bytes, limit));
        return savePreview(jwt, scopeId, userId, parsed.digest, parsed.rows, parsed.fileIssues());
    }

    // Implements: [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-27]
    public ImportBatchResult upload(Jwt jwt, long scopeId, String filename, InputStream input) throws IOException {
        return upload(jwt, scopeId, filename, input, null);
    }

    public ImportBatchResult upload(Jwt jwt, long scopeId, String filename, InputStream input, Integer sheetIndex) throws IOException {
        long actor = userId(jwt);
        authorization.check(jwt, Long.toString(scopeId), UPLOAD);
        if (sheetIndex != null && (sheetIndex < 0 || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "工作表索引仅适用于 Excel");
        }
        ParsedUpload parsed = parseUpload(filename, input, null, (bytes, isCsv, limit, result) ->
                isCsv ? csv.parse(bytes, limit, result::sampleFields) : excel.parseMapping(bytes, limit, sheetIndex, result::sampleFields));
        int index = sheetIndex == null ? 0 : sheetIndex;
        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            authorization.check(jwt, Long.toString(scopeId), UPLOAD);
            Optional<ImportBatchResult> original = successful.find(scopeId, parsed.digest, index);
            if (original.isPresent()) {
                return original.get();
            }
            Batch batch = new Batch();
            batch.scopeId = scopeId;
            batch.uploadedBy = actor;
            batch.fileDigest = parsed.digest;
            batch.sheetIndex = index;
            batch.fileName = SourcePolicy.approvedBasename(filename);
            batch.status = parsed.issues.isEmpty() ? "MAPPING_REQUIRED" : "REJECTED";
            batch.revision = 1;
            batch.createdAt = nowUtc();
            batch.processedAt = batch.createdAt;
            batch.completedAt = parsed.issues.isEmpty() ? null : batch.createdAt;
            batch.issues = write(parsed.issues);
            requireOne(batches.insertBatch(batch), "保存导入批次");
            if (parsed.issues.isEmpty()) {
                saveColumns(batch, parsed);
            }
            return new ImportBatchResult(batch, 0, 0);
        });
    }

    // Implements: [AC-18] [AC-23] [AC-25] [AC-27] [AC-28] [AC-30]
    public ImportBatchResult preview(Jwt jwt, long scopeId, long batchId, long revision, String filename,
                                     InputStream input) throws IOException {
        return preview(jwt, scopeId, batchId, revision, filename, input, Collections.emptyMap());
    }

    public ImportBatchResult preview(Jwt jwt, long scopeId, long batchId, long revision, String filename,
                                     InputStream input, Map<String, String> defaults) throws IOException {
        long actor = userId(jwt);
        authorization.check(jwt, Long.toString(scopeId), PREVIEW);
        Batch original = previewBatch(actor, revision, batches.findBatch(scopeId, batchId));
        List<ColumnSelection> choices = confirmedColumns(mappings.findColumns(scopeId, batchId));
        ParsedUpload parsed = parseUpload(filename, input, original.fileDigest, (bytes, isCsv, limit, upload) ->
                isCsv ? csv.parse(bytes, limit, choices) : excel.parseSelected(bytes, limit, original.sheetIndex, choices));

        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            Optional<Batch> locked = batches.lockBatch(scopeId, batchId);
            authorization.check(jwt, Long.toString(scopeId), PREVIEW);
            Batch batch = previewBatch(actor, revision, locked);
            if (!Arrays.equals(batch.fileDigest, parsed.digest)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, FILE_MISMATCH);
            }
            // Every mapping write increments the locked batch revision. This also guards parsing in flight.
            List<StoredColumn> columns = mappings.findColumns(scopeId, batchId);
            List<String> targets = columns.stream().filter(c -> c.confirmed).map(c -> c.targetField).collect(Collectors.toList());
            targets.addAll(defaults.keySet());
            List<ImportRow> inputRows = parsed.rows.stream().map(row -> row.withSourceDefaults(defaults)).collect(Collectors.toList());
            List<ImportRowValidator.Validation> validations = validator.validateMappedRows(targets, inputRows);
            List<PreparedRow> rows = new ArrayList<>();
            Map<String, ObjectNode> samples = new HashMap<>();
            for (int i = 0; i < parsed.rows.size(); i++) {
                rows.add(prepareRow(scopeId, inputRows.get(i), validations.get(i), samples));
            }
            for (StoredColumn column : columns) {
                String values = sampleJson(samples.get(column.targetField));
                if (!values.equals(column.samples)) {
                    requireOne(mappings.updateSamples(scopeId, batchId, column.sourceIndex, values), "更新获准的映射示例");
                }
            }
            return persistPreview(batch, rows, parsed.fileIssues(), true);
        });
    }

    private Batch previewBatch(long actor, long revision, Optional<Batch> found) {
        Batch batch = found.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!visibility.canReadMapping(batch, actor, visibility.policies(batch.scopeId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        if (batch.revision != revision) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ImportSubmitService.BATCH_REVISION_CONFLICT);
        }
        if ("REJECTED".equals(batch.status) || "COMMITTED".equals(batch.status)) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "终态批次不可重新预览");
        }
        return batch;
    }

    private List<ColumnSelection> confirmedColumns(List<StoredColumn> columns) {
        return columns.stream().filter(c -> c.confirmed)
                .map(c -> new ColumnSelection(c.sourceIndex, c.targetField, c.identityBasis)).collect(Collectors.toList());
    }

    public List<String> sourceHeaders(Jwt jwt, long scopeId, long batchId, long revision,
                                      String filename, InputStream input) throws IOException {
        authorization.check(jwt, Long.toString(scopeId), AuthorizationClient.Action.READ_MAPPING);
        Batch batch = previewBatch(userId(jwt), revision, batches.findBatch(scopeId, batchId));
        ParsedUpload parsed = parseUpload(filename, input, batch.fileDigest, (bytes, isCsv, limit, result) -> {
            result.headers = isCsv ? csv.sourceHeaders(bytes) : excel.sourceHeaders(bytes, batch.sheetIndex);
            return Collections.emptyList();
        });
        if (!Arrays.equals(batch.fileDigest, parsed.digest)) throw new ResponseStatusException(HttpStatus.CONFLICT, FILE_MISMATCH);
        if (parsed.headers == null) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "无法读取原文件表头");
        return parsed.headers;
    }

    // AC-40: the provider receives only unique text from eligible, unambiguous columns.
    public List<String> tagTexts(Jwt jwt, long scope, long id, long revision, String name, InputStream input) throws IOException {
        authorization.check(jwt, Long.toString(scope), AuthorizationClient.Action.READ_MAPPING);
        authorization.check(jwt, Long.toString(scope), AuthorizationClient.Action.QUERY_RESULT);
        long actor = userId(jwt);
        Batch batch = previewBatch(actor, revision, batches.findBatch(scope, id));
        List<StoredColumn> columns = mappings.findColumns(scope, id);
        java.util.function.Function<List<String>, Map<Integer,String>> select = headers -> tagColumns(columns, headers);
        ParsedUpload parsed = parseUpload(name, input, batch.fileDigest, (bytes, isCsv, limit, upload) ->
                isCsv ? csv.parse(bytes, limit, select) : excel.parseMapping(bytes, limit, batch.sheetIndex, select));
        if (!Arrays.equals(parsed.digest, batch.fileDigest)) throw new ResponseStatusException(HttpStatus.CONFLICT, FILE_MISMATCH);
        if (!parsed.issues.isEmpty()) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "无法读取技能列");
        Map<Long, Set<String>> allowed = new HashMap<>();
        scopes.modelPolicies(scope).forEach(p -> allowed.put(p.sourceId, sourcePolicy.displayFields(p.sourceId, p.displayFields)));
        Map<String, Optional<SourceUse>> sources = new HashMap<>();
        Set<String> texts = new java.util.LinkedHashSet<>();
        for (ImportRow row : parsed.rows) {
            Map<String, String> fields = row.getFields();
            String channel = fields.get("sourceChannel");
            if (ImportRow.isBlank(channel)) {
                if (batch.uploadedBy != actor) continue;
                Optional<SourceUse> filePolicy = sources.computeIfAbsent(SourcePolicy.FILE_CHANNEL, key -> scopes.findSourceUse(scope, key));
                if (filePolicy.isPresent()) {
                    SourceUse grant = filePolicy.get();
                    if (!grant.canAcquire() || !allowed.getOrDefault(grant.getSourceId(), Collections.emptySet()).contains("descriptionExcerpt")
                            || !sourcePolicy.retainFields(grant.getSourceId(), grant.getRetainFields()).contains("descriptionExcerpt")) continue;
                }
                String text = SourcePolicy.fileDescription(fields.get("descriptionExcerpt"));
                if (!text.isEmpty()) texts.add(text);
                continue;
            }
            Optional<SourceUse> use = sources.computeIfAbsent(channel, key -> scopes.findSourceUse(scope, key));
            if (!use.isPresent() || !use.get().canAcquire()) continue;
            SourceUse source = use.get();
            Set<String> approved = allowed.getOrDefault(source.getSourceId(), Collections.emptySet());
            Map<String, String> retained = sourcePolicy.retain(source, channel, fields, fields.get("descriptionExcerpt"));
            for (String field : Arrays.asList("skillRequirements", "descriptionExcerpt")) {
                String value = retained.get(field);
                if (approved.contains(field) && !ImportRow.isBlank(value)) texts.add(value);
            }
        }
        return new ArrayList<>(texts);
    }

    private static Map<Integer,String> tagColumns(List<StoredColumn> columns, List<String> headers) {
        Map<Integer,String> selected = new LinkedHashMap<>();
        Set<String> duplicates = new HashSet<>();
        for (StoredColumn column : columns) {
            String header = headers.get(column.sourceIndex - 1);
            String target = column.targetField;
            // A recognizable source still governs inference when the user skips that column for import.
            if (Arrays.asList("来源渠道","授权来源","数据来源","来源").contains(header)) target = "sourceChannel";
            else if (!column.confirmed && target == null) target = ImportTemplate.prefilledTarget(header);
            if (!Arrays.asList("sourceChannel","skillRequirements","descriptionExcerpt").contains(target)) continue;
            if (selected.containsValue(target)) duplicates.add(target);
            selected.put(column.sourceIndex, target);
        }
        if (duplicates.contains("sourceChannel")) return Collections.emptyMap();
        selected.values().removeAll(duplicates);
        return selected;
    }

    private interface RowReader {
        List<ImportRow> read(InputStream input, boolean csvFile, int limit, ParsedUpload parsed) throws IOException;
    }

    private ParsedUpload parseUpload(String filename, InputStream input, byte[] expectedDigest, RowReader reader) throws IOException {
        String name = filename.toLowerCase(Locale.ROOT);
        boolean csvFile = name.endsWith(".csv");
        if (!csvFile && !name.endsWith(".xlsx")) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "仅支持 .xlsx 和 UTF-8 CSV");
        }
        ParsedUpload parsed = new ParsedUpload();
        uploadLimits.acquire();
        long started = System.nanoTime();
        try {
            byte[] file = uploadLimits.readFile(input);
            parsed.digest = sha256().digest(file);
            if (expectedDigest != null && !Arrays.equals(expectedDigest, parsed.digest)) {
                return parsed;
            }
            int maxRows = uploadLimits.maxDataRows();
            try (InputStream bytes = new ByteArrayInputStream(file)) {
                if (!csvFile) {
                    uploadLimits.checkWorkbook(file);
                }
                parsed.rows = reader.read(bytes, csvFile, maxRows, parsed);
            } catch (ImportTemplateException problem) {
                parsed.issues = Collections.singletonList(issue("INVALID_FIELD", null, problem.getMessage(), problem.getRowNumber()));
            }
            return parsed;
        } finally {
            ImportRequestLog.parsing(System.nanoTime() - started);
            uploadLimits.release();
        }
    }

    private static final class ParsedUpload {
        byte[] digest;
        List<String> headers;
        List<ColumnMapping> columns = Collections.emptyList();
        List<ImportRow> rows = Collections.emptyList();
        List<Map<String, Object>> issues = Collections.emptyList();

        List<Map<String, Object>> fileIssues() {
            return rows.isEmpty() && issues.isEmpty()
                    ? Collections.singletonList(issue("INVALID_FIELD", null, "文件缺少招聘发布数据", null)) : issues;
        }

        // Repeated target names keep their positions. Their meaning requires manual confirmation.
        Map<Integer, String> sampleFields(List<String> headers) {
            columns = ImportTemplate.prefill(headers);
            Set<String> seen = new HashSet<>();
            Set<String> ambiguous = new HashSet<>();
            for (ColumnMapping column : columns) {
                if (!seen.add(column.targetField)) {
                    ambiguous.add(column.targetField);
                }
            }
            Map<Integer, String> fields = new LinkedHashMap<>();
            for (ColumnMapping column : columns) {
                if (column.targetField != null && !ambiguous.contains(column.targetField)) {
                    fields.put(column.sourceIndex, column.targetField);
                }
            }
            return fields;
        }
    }

    // Implements: [INV-01] [AC-24] [AC-25] [AC-27]. Only the first approved example per field is needed.
    private void saveColumns(Batch batch, ParsedUpload parsed) {
        Map<String, ObjectNode> samples = new HashMap<>();
        Map<String, SourceUse> sources = new HashMap<>();
        for (ImportRow row : parsed.rows) {
            Map<String, String> fields = row.getFields();
            String channel = fields.get("sourceChannel");
            if (channel == null) {
                continue;
            }
            try {
                SourceUse source = sources.computeIfAbsent(channel, key -> sourcePolicy.requireSourceUse(batch.scopeId, key));
                Map<String, String> retained = sourcePolicy.retain(source, channel, fields, fields.get("descriptionExcerpt"));
                collectSamples(samples, source, retained);
            } catch (AccessDeniedException denied) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问", denied);
            }
        }
        for (ColumnMapping column : parsed.columns) {
            String sourceName = SourcePolicy.approvedSourceName(column.sourceName);
            String values = sampleJson(samples.get(column.targetField));
            requireOne(batches.insertColumn(batch, column, sourceName, values), "保存本批列映射");
        }
    }

    private String sampleJson(ObjectNode sample) {
        return sample == null ? "[]" : write(Collections.singletonList(sample));
    }

    private void collectSamples(Map<String, ObjectNode> samples, SourceUse source, Map<String, String> retained) {
        SourcePolicy.project(retained, sourcePolicy.displayFields(source.getSourceId(), source.getDisplayFields()))
                .forEach((field, value) -> samples.computeIfAbsent(field, key -> json.createObjectNode()
                        .put("sourceId", Long.toString(source.getSourceId())).put("value", value)));
    }

    // Implements: [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-26] [INV-07].
    private ImportBatchResult savePreview(Jwt jwt, long scopeId, long userId, byte[] digest, List<ImportRow> input,
                                          List<Map<String, Object>> batchIssues) {
        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            authorization.check(jwt, Long.toString(scopeId), PREVIEW);
            Optional<ImportBatchResult> original = successful.find(scopeId, digest, 0);
            if (original.isPresent()) {
                return original.get();
            }
            List<PreparedRow> rows = new ArrayList<>();
            for (ImportRow importRow : input) {
                rows.add(prepareRow(scopeId, importRow, validator.validate(importRow), null));
            }
            Batch batch = new Batch();
            batch.scopeId = scopeId;
            batch.uploadedBy = userId;
            batch.fileDigest = digest;
            batch.createdAt = nowUtc();
            return persistPreview(batch, rows, batchIssues, false);
        });
    }

    private ImportBatchResult persistPreview(Batch batch, List<PreparedRow> rows,
                                             List<Map<String, Object>> batchIssues, boolean replace) {
        review.decide(batch.scopeId, rows);
        int errorRows = (int) rows.stream().filter(prepared -> prepared.row.action == null).count();
        boolean rejected = errorRows > 0 || !batchIssues.isEmpty();
        if (replace) {
            restoreConfirmations(batch, rows);
            batches.deleteChanges(batch.scopeId, batch.id);
            batches.deleteRows(batch.scopeId, batch.id);
        }
        boolean pending = rows.stream().flatMap(prepared -> prepared.changes.stream()).anyMatch(change -> change.confirmedBy == null);
        batch.status = rejected ? "REJECTED" : pending ? "REVIEW_REQUIRED" : "READY";
        batch.processedAt = replace ? nowUtc() : batch.createdAt;
        batch.completedAt = rejected ? batch.processedAt : null;
        batch.issues = write(batchIssues);
        if (replace) {
            requireOne(batches.updatePreview(batch), "更新本批预览与修订号");
            batch.revision++;
        } else {
            batch.revision = 1;
            requireOne(batches.insertBatch(batch), "保存导入批次");
        }
        for (PreparedRow prepared : rows) {
            Row row = prepared.row;
            row.batchId = batch.id;
            row.fields = write(prepared.fields);
            row.issues = write(prepared.issues);
            row.matchSnapshot = prepared.snapshot == null ? null : write(prepared.snapshot);
            requireOne(batches.insertRow(row), "保存导入行");
            if (!rejected) {
                for (FieldChange change : prepared.changes) {
                    change.batchId = batch.id;
                    requireOne(batches.insertChange(change), "保存待核验字段差异");
                }
            }
        }
        int inserts = rejected ? 0 : (int) rows.stream().filter(prepared -> "INSERT".equals(prepared.row.action)).count();
        return new ImportBatchResult(batch, inserts, errorRows);
    }

    // Implements: [AC-30]. Carry forward only the same confirmed difference and source evidence.
    private void restoreConfirmations(Batch batch, List<PreparedRow> rows) {
        Map<Integer, Map<String, FieldChange>> confirmed = batches.findChanges(batch.scopeId, batch.id).stream()
                .filter(change -> change.confirmedBy != null && !SourcePolicy.containsContactLine(change.basis))
                .collect(Collectors.groupingBy(change -> change.rowNumber, Collectors.toMap(change -> change.field, change -> change)));
        if (confirmed.isEmpty()) {
            return;
        }
        Map<Long, SourcePolicyMapper.DisplayPolicy> policies = visibility.policies(batch.scopeId);
        Map<Integer, Row> previousRows = batches.findRows(batch.scopeId, batch.id).stream()
                .collect(Collectors.toMap(row -> row.rowNumber, row -> row));
        for (PreparedRow prepared : rows) {
            Row next = prepared.row;
            Row previous = previousRows.get(next.rowNumber);
            if (previous == null || previous.publicationId == null || !Objects.equals(previous.publicationId, next.publicationId)
                    || !Objects.equals(previous.sourceId, next.sourceId) || !Objects.equals(previous.obtainedAt, next.obtainedAt)
                    || !Objects.equals(previous.sourcePublicationNumber, next.sourcePublicationNumber)
                    || !Objects.equals(previous.originalUrl, next.originalUrl) || !Objects.equals(previous.provenance, next.provenance)) {
                continue;
            }
            for (FieldChange change : prepared.changes) {
                FieldChange old = confirmed.getOrDefault(next.rowNumber, Collections.emptyMap()).get(change.field);
                if (old != null && Objects.equals(old.previousValue, change.previousValue)
                        && Objects.equals(old.proposedValue, change.proposedValue)
                        && Objects.equals(old.previousEvidenceId, change.previousEvidenceId) && sourcePolicy.canConfirm(old, policies)
                        && sourcePolicy.canCheckEvidence(old, policies)) {
                    change.confirmedBy = old.confirmedBy;
                    change.confirmedAt = old.confirmedAt;
                    change.basis = old.basis;
                }
            }
        }
    }

    private PreparedRow prepareRow(long scopeId, ImportRow input, ImportRowValidator.Validation validation,
                                   Map<String, ObjectNode> samples) {
        Row row = new Row();
        row.scopeId = scopeId;
        row.rowNumber = input.getRowNumber();
        Map<String, String> retained = new LinkedHashMap<>();
        String sourceChannel = input.getFields().get("sourceChannel");
        boolean fileOrigin = ImportRow.isBlank(sourceChannel);
        if (fileOrigin) sourceChannel = SourcePolicy.FILE_CHANNEL;
        Map<String, String> fields = new LinkedHashMap<>(validation.getValidRow().orElse(input).getFields());
        validation.getIssues().forEach(problem -> problem.getFields().forEach(fields::remove));
        try {
            SourceUse source = fileOrigin ? sourcePolicy.fileImportPolicy(scopeId) : sourcePolicy.requireSourceUse(scopeId, sourceChannel);
            retained = sourcePolicy.retain(source, sourceChannel, fields, fields.getOrDefault("descriptionExcerpt", fields.get("jobDescription")));
            if (samples != null && validation.getValidRow().isPresent()) {
                collectSamples(samples, source, retained);
            }
            if (!retained.containsKey("sourceChannel")) throw new AccessDeniedException("来源用途不允许留存来源");
            row.sourceId = source.getSourceId();
            // Implements: [AC-24] [AC-29]. Assess the input before applying the source projection.
            row.missingAnalysisFields = write(validation.missingAnalysisFields(
                    sourcePolicy.retainFields(row.sourceId, source.getRetainFields()),
                    sourcePolicy.displayFields(row.sourceId, source.getDisplayFields())));
        } catch (AccessDeniedException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问", denied);
        }
        if (validation.getIssues().isEmpty()) {
            validation = validator.validate(new ImportRow(row.rowNumber, retained));
        }
        List<Map<String, Object>> issues = new ArrayList<>();
        for (ImportRowValidator.Issue problem : validation.getIssues()) {
            issues.add(issue(problem.getCode(), problem.getFields().get(0), problem.getMessage(), null));
        }
        String obtainedAt = retained.remove("obtainedAt");
        if (obtainedAt != null) {
            row.obtainedAt = OffsetDateTime.parse(obtainedAt.trim()).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        }
        row.sourcePublicationNumber = retained.remove("sourcePublicationNumber");
        row.originalUrl = retained.remove("originalUrl");
        row.provenance = retained.remove("provenance");
        retained.remove("sourceChannel");
        return new PreparedRow(row, issues.isEmpty() ? retained : Collections.emptyMap(), issues);
    }

    private String write(Object data) {
        try {
            return json.writeValueAsString(data);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法序列化受控预览", failure);
        }
    }

    static Map<String, Object> issue(String code, String field, String message, Integer rowNumber) {
        Map<String, Object> issue = new LinkedHashMap<>();
        issue.put("severity", "ERROR");
        issue.put("code", code);
        issue.put("message", message);
        if (field != null) {
            issue.put("field", field);
        }
        if (rowNumber != null) {
            issue.put("rowNumber", rowNumber);
        }
        return issue;
    }

    static TransactionTemplate importTransaction(PlatformTransactionManager manager) {
        TransactionTemplate transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    static void lockScope(SourcePolicyMapper scopes, long scopeId) {
        scopes.lockScope(scopeId).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.FORBIDDEN, "授权范围不可用"));
    }

    static long userId(Jwt jwt) {
        try {
            long id = Long.parseLong(jwt.getSubject());
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException failure) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户身份无效", failure);
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户身份无效");
    }

    static LocalDateTime nowUtc() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 不可用", failure);
        }
    }

    static void requireOne(int affectedRows, String operation) {
        if (affectedRows != 1) {
            throw new IllegalStateException(operation + "影响了 " + affectedRows + " 行");
        }
    }
}
