package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static com.yt.data.service.ImportPreviewService.importTransaction;
import static com.yt.data.service.ImportPreviewService.lockScope;
import static com.yt.data.service.ImportPreviewService.nowUtc;
import static com.yt.data.service.ImportPreviewService.requireOne;
import static com.yt.data.service.ImportPreviewService.sha256;

@Service
public class ImportSubmitService {
    private static final TypeReference<Map<String, String>> FIELDS = new TypeReference<Map<String, String>>() { };
    private final AuthorizationClient authorization;
    private final SourcePolicyMapper scopes;
    private final SourcePolicy sourcePolicy;
    private final ImportBatchMapper batches;
    private final PublicationMapper publications;
    private final TransactionTemplate transaction;
    private final ObjectMapper json;
    private final ImportBatchVisibility visibility;

    public ImportSubmitService(AuthorizationClient authorization, SourcePolicyMapper scopes, SourcePolicy sourcePolicy,
                               ImportBatchMapper batches, PublicationMapper publications,
                               PlatformTransactionManager transactions, ObjectMapper json, ImportBatchVisibility visibility) {
        this.authorization = authorization;
        this.scopes = scopes;
        this.sourcePolicy = sourcePolicy;
        this.batches = batches;
        this.publications = publications;
        this.transaction = importTransaction(transactions);
        this.json = json;
        this.visibility = visibility;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [INV-07] [AC-02] [AC-18] [AC-25]
    public ImportBatchResult submit(Jwt jwt, long scopeId, long batchId, long revision) {
        return transaction.execute(status -> {
            lockScope(scopes, scopeId);
            Optional<Batch> locked = batches.lockBatch(scopeId, batchId);
            authorization.check(jwt, Long.toString(scopeId), SUBMIT);
            Batch batch = locked.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "导入批次不可用"));
            List<Row> rows = batches.findRows(scopeId, batch.id);
            visibility.project(batch, rows, visibility.policies(scopeId))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "导入批次不可用"));
            List<Map<String, String>> fields = checkSourceUse(rows);

            if ("COMMITTED".equals(batch.status)) {
                return new ImportBatchResult(batch, rows.size(), 0);
            }
            Optional<Batch> committed = batches.findCommittedByDigest(scopeId, batch.fileDigest);
            if (committed.isPresent()) {
                Batch original = committed.get();
                List<Row> originalRows = batches.findRows(scopeId, original.id);
                checkSourceUse(originalRows);
                return new ImportBatchResult(original, originalRows.size(), 0);
            }
            if (batch.revision != revision) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "BATCH_REVISION_CONFLICT");
            }
            if (!"READY".equals(batch.status) || !"[]".equals(batch.issues) || rows.isEmpty()
                    || rows.stream().anyMatch(row -> !"INSERT".equals(row.action) || !"[]".equals(row.issues)
                    || row.sourceId == null || row.obtainedAt == null || row.publicationId != null)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "导入批次不可提交");
            }

            LocalDateTime completedAt = nowUtc();
            for (int index = 0; index < rows.size(); index++) {
                Row row = rows.get(index);
                Publication publication = newPublication(scopeId, fields.get(index), completedAt);
                requireOne(publications.insertPublication(publication), "写入招聘发布");
                requireOne(publications.insertEvidence(scopeId, publication.id, batch.id, row.rowNumber), "写入来源证据");
                requireOne(batches.linkPublishedRow(scopeId, batch.id, row.rowNumber, publication.id), "关联导入行");
            }
            requireOne(batches.commitBatch(scopeId, batch.id, revision, completedAt), "更新批次生效结果");
            batch.status = "COMMITTED";
            batch.completedAt = completedAt;
            return new ImportBatchResult(batch, rows.size(), 0);
        });
    }

    private List<Map<String, String>> checkSourceUse(List<Row> rows) {
        List<Map<String, String>> fieldsByRow = new ArrayList<>();
        for (Row row : rows) {
            Map<String, String> data;
            try {
                data = json.readValue(row.fields, FIELDS);
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("导入行的受控字段无效，行号 " + row.rowNumber, failure);
            }
            if (row.sourceId != null) {
                Set<String> retained = new LinkedHashSet<>(data.keySet());
                retained.add("sourceChannel");
                addRetainedField(retained, "obtainedAt", row.obtainedAt);
                addRetainedField(retained, "sourcePublicationNumber", row.sourcePublicationNumber);
                addRetainedField(retained, "originalUrl", row.originalUrl);
                addRetainedField(retained, "provenance", row.provenance);
                try {
                    sourcePolicy.checkRetainedSource(row.scopeId, row.sourceId, retained);
                } catch (AccessDeniedException denied) {
                    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问", denied);
                }
            }
            fieldsByRow.add(data);
        }
        return fieldsByRow;
    }

    private static void addRetainedField(Set<String> retained, String field, Object value) {
        if (value != null) {
            retained.add(field);
        }
    }

    private static Publication newPublication(long scopeId, Map<String, String> fields, LocalDateTime effectiveAt) {
        Publication publication = new Publication();
        publication.scopeId = scopeId;
        publication.companyName = fields.get("companyName");
        publication.jobTitle = fields.get("jobTitle");
        String publishedOn = fields.get("publishedOn");
        publication.publishedOn = publishedOn == null ? null : LocalDate.parse(publishedOn);
        publication.headcount = fields.get("headcount");
        publication.region = fields.get("region");
        publication.education = fields.get("education");
        publication.experience = fields.get("experience");
        publication.salary = fields.get("salary");
        publication.descriptionExcerpt = fields.get("descriptionExcerpt");
        publication.skillRequirements = fields.get("skillRequirements");
        publication.toolRequirements = fields.get("toolRequirements");
        publication.engineeringCapabilities = fields.get("engineeringCapabilities");
        publication.effectiveAt = effectiveAt;
        MessageDigest names = sha256();
        addDigestPart(names, publication.companyName);
        addDigestPart(names, publication.jobTitle);
        publication.nameDigest = names.digest();
        return publication;
    }

    private static void addDigestPart(MessageDigest digest, String part) {
        byte[] encoded = part.trim().getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(encoded.length).array());
        digest.update(encoded);
    }
}
