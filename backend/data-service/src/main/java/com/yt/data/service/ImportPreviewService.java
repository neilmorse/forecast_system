package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.ImportRow;
import com.yt.data.parse.ImportTemplateException;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ReviewPreview.PreparedRow;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
    private final long maxFileBytes;

    public ImportPreviewService(AuthorizationClient authorization, SourcePolicyMapper scopes, SourcePolicy sourcePolicy,
                                ImportBatchMapper batches, ReviewPreview review, SuccessfulImports successful,
                                PlatformTransactionManager transactions, ObjectMapper json,
                                CsvImportParser csv, ExcelImportParser excel, ImportRowValidator validator,
                                @Value("${spring.servlet.multipart.max-file-size:1MB}") String maxFileSize) {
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
        this.maxFileBytes = DataSize.parse(maxFileSize).toBytes();
        if (maxFileBytes <= 0 || maxFileBytes >= Integer.MAX_VALUE) {
            throw new IllegalArgumentException("导入文件上限须为可缓冲的正字节数");
        }
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [INV-07] [AC-02] [AC-18] [AC-24] [AC-25]
    public ImportBatchResult preview(Jwt jwt, long scopeId, String filename, InputStream input) throws IOException {
        long userId = userId(jwt);
        authorization.check(jwt, Long.toString(scopeId), UPLOAD);
        String name = filename.toLowerCase(Locale.ROOT);
        boolean csvFile = name.endsWith(".csv");
        if (!csvFile && !name.endsWith(".xlsx")) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "仅支持 .xlsx 和 UTF-8 CSV");
        }

        byte[] file = readFile(input);
        byte[] digest = sha256().digest(file);
        List<ImportRow> rows;
        try (InputStream bytes = new ByteArrayInputStream(file)) {
            rows = csvFile ? csv.parse(bytes) : excel.parse(bytes);
        } catch (ImportTemplateException problem) {
            return savePreview(jwt, scopeId, userId, digest, Collections.emptyList(),
                    Collections.singletonList(issue("INVALID_FIELD", null, problem.getMessage(), problem.getRowNumber())));
        }
        List<Map<String, Object>> fileIssues = rows.isEmpty()
                ? Collections.singletonList(issue("INVALID_FIELD", null, "文件缺少招聘发布数据", null))
                : Collections.emptyList();
        return savePreview(jwt, scopeId, userId, digest, rows, fileIssues);
    }

    // Implements: [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-26] [INV-07].
    private ImportBatchResult savePreview(Jwt jwt, long scopeId, long userId, byte[] digest, List<ImportRow> input,
                                          List<Map<String, Object>> batchIssues) {
        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            authorization.check(jwt, Long.toString(scopeId), PREVIEW);
            Optional<ImportBatchResult> original = successful.find(scopeId, digest);
            if (original.isPresent()) {
                return original.get();
            }
            List<PreparedRow> rows = new ArrayList<>();
            for (ImportRow importRow : input) {
                rows.add(prepareRow(scopeId, importRow));
            }
            review.decide(scopeId, rows);
            int errorRows = (int) rows.stream().filter(prepared -> prepared.row.action == null).count();
            boolean rejected = errorRows > 0 || !batchIssues.isEmpty();
            boolean pending = rows.stream().anyMatch(prepared -> !prepared.changes.isEmpty());
            Batch batch = new Batch();
            batch.scopeId = scopeId;
            batch.uploadedBy = userId;
            batch.fileDigest = digest;
            batch.status = rejected ? "REJECTED" : pending ? "REVIEW_REQUIRED" : "READY";
            batch.revision = 1;
            batch.createdAt = nowUtc();
            batch.completedAt = rejected ? batch.createdAt : null;
            batch.issues = write(batchIssues);
            requireOne(batches.insertBatch(batch), "保存导入批次");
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
        });
    }

    private PreparedRow prepareRow(long scopeId, ImportRow input) {
        Row row = new Row();
        row.scopeId = scopeId;
        row.rowNumber = input.getRowNumber();
        ImportRowValidator.Validation validation = validator.validate(input);
        Map<String, String> retained = new LinkedHashMap<>();
        String sourceChannel = input.getFields().get("sourceChannel");
        // Implements: [INV-01] [AC-18] [AC-25]. Record missing input before applying retention.
        row.sourceMissing = sourceChannel == null || sourceChannel.trim().isEmpty();
        if (!row.sourceMissing) {
            Map<String, String> fields = new LinkedHashMap<>(validation.getValidRow().orElse(input).getFields());
            validation.getIssues().forEach(problem -> problem.getFields().forEach(fields::remove));
            try {
                SourceUse source = sourcePolicy.requireSourceUse(scopeId, sourceChannel);
                retained = sourcePolicy.retain(source, sourceChannel, fields, fields.get("jobDescription"));
                if (retained.containsKey("sourceChannel")) {
                    row.sourceId = source.getSourceId();
                }
            } catch (AccessDeniedException denied) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问", denied);
            }
            if (validation.getIssues().isEmpty()) {
                validation = validator.validate(new ImportRow(row.rowNumber, retained));
            }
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

    private byte[] readFile(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if ((long) bytes.size() + count > maxFileBytes) {
                throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "导入文件超过上传上限");
            }
            bytes.write(buffer, 0, count);
        }
        return bytes.toByteArray();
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
