package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportBatchVisibility.Issue;
import com.yt.data.service.ReviewPreview.PreparedRow;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yt.data.mapper.PublicationIdentityMapper.ORIGINAL_URL;
import static com.yt.data.mapper.PublicationIdentityMapper.SOURCE_NUMBER;
import static com.yt.data.security.AuthorizationClient.Action.SUBMIT;
import static com.yt.data.service.ImportPreviewService.importTransaction;
import static com.yt.data.service.ImportPreviewService.issue;
import static com.yt.data.service.ImportPreviewService.lockScope;
import static com.yt.data.service.ImportPreviewService.nowUtc;
import static com.yt.data.service.ImportPreviewService.requireOne;
import static com.yt.data.service.PublicationMatcher.digest;
import static com.yt.data.service.PublicationMatcher.normalizeIdentifier;

@Service
public class ImportSubmitService {
    public static final String PREVIEW_REQUIRED = "PREVIEW_REQUIRED";
    public static final String PREVIEW_STALE = "PREVIEW_STALE";
    public static final String BATCH_REVISION_CONFLICT = "BATCH_REVISION_CONFLICT";

    private final AuthorizationClient authorization;
    private final SourcePolicyMapper scopes;
    private final SourcePolicy sourcePolicy;
    private final ImportBatchMapper batches;
    private final PublicationMapper publications;
    private final PublicationIdentityMapper identities;
    private final TransactionTemplate transaction;
    private final ImportBatchVisibility visibility;
    private final SuccessfulImports successful;
    private final ReviewPreview review;
    private final ObjectMapper json;

    public ImportSubmitService(AuthorizationClient authorization, SourcePolicyMapper scopes, SourcePolicy sourcePolicy,
                               ImportBatchMapper batches, PublicationMapper publications,
                               PublicationIdentityMapper identities, PlatformTransactionManager transactions, ImportBatchVisibility visibility,
                               SuccessfulImports successful, ReviewPreview review, ObjectMapper json) {
        this.authorization = authorization;
        this.scopes = scopes;
        this.sourcePolicy = sourcePolicy;
        this.batches = batches;
        this.publications = publications;
        this.identities = identities;
        this.transaction = importTransaction(transactions);
        this.visibility = visibility;
        this.successful = successful;
        this.review = review;
        this.json = json;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [INV-07] [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-25] [AC-26].
    public ImportBatchResult submit(Jwt jwt, long scopeId, long batchId, long revision) {
        Optional<ImportBatchResult> result = transaction.execute(status -> {
            lockScope(scopes, scopeId);
            Optional<Batch> locked = batches.lockBatch(scopeId, batchId);
            authorization.check(jwt, Long.toString(scopeId), SUBMIT);
            Batch batch = locked.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "导入批次不可用"));
            if ("MAPPING_REQUIRED".equals(batch.status) || "PENDING_VALIDATION".equals(batch.status)) {
                if (batch.uploadedBy != ImportPreviewService.userId(jwt)) {
                    throw new ResponseStatusException(HttpStatus.NOT_FOUND);
                }
                Optional<ImportBatchResult> original = successful.find(scopeId, batch.fileDigest, batch.sheetIndex);
                if (original.isPresent()) {
                    return original;
                }
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        revision == batch.revision ? PREVIEW_REQUIRED : BATCH_REVISION_CONFLICT);
            }
            List<Row> rows = batches.findRows(scopeId, batch.id);
            Map<Long, DisplayPolicy> policies = visibility.policies(scopeId);
            visibility.project(batch, rows, policies)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "导入批次不可用"));
            List<Map<String, String>> fields = new ArrayList<>();
            rows.forEach(row -> fields.add(sourcePolicy.checkRetainedRow(row)));
            Optional<ImportBatchResult> committed = successful.find(scopeId, batch.fileDigest, batch.sheetIndex);
            if (committed.isPresent()) {
                return committed;
            }
            if (batch.revision != revision) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, BATCH_REVISION_CONFLICT);
            }
            if ((!"READY".equals(batch.status) && !"REVIEW_REQUIRED".equals(batch.status)) || !"[]".equals(batch.issues)
                    || rows.isEmpty() || rows.stream().anyMatch(row -> row.action == null || row.sourceId == null
                    || visibility.rowIssues(row).stream().anyMatch(issue -> !"WARNING".equals(issue.severity)))) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "导入批次不可提交");
            }
            List<FieldChange> changes = batches.findChanges(scopeId, batchId);
            if (changes.stream().anyMatch(change -> !sourcePolicy.canConfirm(change, policies)
                    || (change.confirmedBy != null && !sourcePolicy.canCheckEvidence(change, policies)))) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许核验");
            }
            List<PreparedRow> decisions = currentDecisions(scopeId, rows, fields);
            for (int index = 0; index < rows.size(); index++) {
                if (!matchesPreview(rows.get(index), decisions.get(index))) {
                    rejectStalePreview(batch);
                    return Optional.empty();
                }
            }
            for (FieldChange change : changes) {
                if (SourcePolicy.containsContactLine(change.basis)) {
                    throw new ConfirmationService.RestrictedBasis(change.rowNumber, change.field);
                }
            }
            List<FieldChange> unconfirmed = changes.stream().filter(change -> change.confirmedBy == null).collect(Collectors.toList());
            if (!unconfirmed.isEmpty()) {
                return Optional.of(rejectUnconfirmed(batch, rows, unconfirmed));
            }
            if (!"READY".equals(batch.status)) {
                throw new IllegalStateException("核验齐全的导入批次未就绪");
            }

            LocalDateTime completedAt = nowUtc();
            int inserts = publish(batch, decisions, changes, completedAt, policies);
            requireOne(batches.commitBatch(scopeId, batch.id, revision, completedAt), "更新批次生效结果");
            successful.record(batch);
            batch.status = "COMMITTED";
            batch.completedAt = completedAt;
            batch.processedAt = completedAt;
            return Optional.of(new ImportBatchResult(batch, inserts, 0));
        });
        // The rejection is queryable before the conflict is reported.
        return result.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, PREVIEW_STALE));
    }

    private void rejectStalePreview(Batch batch) {
        try {
            batch.issues = json.writeValueAsString(Collections.singletonList(
                    issue(PREVIEW_STALE, null, "预览已过期，请重新预览并核对", null)));
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法保存预览过期的批次问题", failure);
        }
        rejectBatch(batch);
    }

    private ImportBatchResult rejectUnconfirmed(Batch batch, List<Row> rows, List<FieldChange> unconfirmed) {
        Map<Integer, List<FieldChange>> byRow = unconfirmed.stream().collect(Collectors.groupingBy(change -> change.rowNumber));
        for (Row row : rows) {
            List<FieldChange> missing = byRow.get(row.rowNumber);
            if (missing == null) {
                continue;
            }
            List<Issue> issues = visibility.rowIssues(row);
            for (FieldChange change : missing) {
                Issue issue = new Issue();
                issue.severity = "ERROR";
                issue.code = "UNCONFIRMED_UPDATE";
                issue.rowNumber = row.rowNumber;
                issue.field = change.field;
                issue.message = "更新字段尚未核验";
                issues.add(issue);
            }
            try {
                row.issues = json.writeValueAsString(issues);
            } catch (JsonProcessingException failure) {
                throw new IllegalStateException("无法保存未核验的行问题", failure);
            }
            requireOne(batches.saveRowIssues(row), "保存未核验的行问题");
        }
        rejectBatch(batch);
        return new ImportBatchResult(batch, 0, byRow.size());
    }

    private void rejectBatch(Batch batch) {
        batch.completedAt = nowUtc();
        batch.processedAt = batch.completedAt;
        requireOne(batches.rejectBatch(batch), "退回导入批次");
        batch.status = "REJECTED";
    }

    private List<PreparedRow> currentDecisions(long scopeId, List<Row> rows, List<Map<String, String>> fields) {
        List<PreparedRow> decisions = new ArrayList<>();
        for (int index = 0; index < rows.size(); index++) {
            Row stored = rows.get(index);
            Row input = new Row();
            input.scopeId = scopeId;
            input.rowNumber = stored.rowNumber;
            input.sourceId = stored.sourceId;
            input.sourcePublicationNumber = stored.sourcePublicationNumber;
            input.originalUrl = stored.originalUrl;
            decisions.add(new PreparedRow(input, fields.get(index), new ArrayList<>()));
        }
        review.decide(scopeId, decisions);
        return decisions;
    }

    // Implements: [AC-21] [AC-23] [INV-07]. The scope lock protects this comparison through publication.
    private boolean matchesPreview(Row stored, PreparedRow decision) {
        if (decision.snapshot == null || !Objects.equals(stored.action, decision.row.action)
                || !Objects.equals(stored.publicationId, decision.row.publicationId)) {
            return false;
        }
        try {
            JsonNode previous = json.readTree(stored.matchSnapshot);
            // Parse both snapshots as JSON so IDs and versions use the same numeric node types.
            JsonNode current = json.readTree(json.writeValueAsString(decision.snapshot));
            return previous.equals(current);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("无法比较导入行匹配快照", failure);
        }
    }

    private int publish(Batch batch, List<PreparedRow> decisions, List<FieldChange> changes, LocalDateTime completedAt, Map<Long, DisplayPolicy> policies) {
        Map<Integer, Map<String, String>> approved = new HashMap<>();
        changes.forEach(change -> approved.computeIfAbsent(change.rowNumber, ignored -> new LinkedHashMap<>())
                .put(change.field, change.proposedValue));
        Map<Integer, Long> inserted = new HashMap<>();
        Map<Integer, Set<String>> fieldSources = new HashMap<>();
        Set<Long> versions = new LinkedHashSet<>();
        for (PreparedRow decision : decisions) {
            Row row = decision.row;
            Long publicationId = row.publicationId;
            if ("INSERT".equals(row.action)) {
                Publication publication = newPublication(batch.scopeId, decision.fields, completedAt);
                requireOne(publications.insertPublication(publication), "写入招聘发布");
                publicationId = publication.id;
                inserted.put(row.rowNumber, publicationId);
                fieldSources.put(row.rowNumber, decision.fields.keySet());
            } else if ("UPDATE".equals(row.action)) {
                Map<String, String> fields = approved.get(row.rowNumber);
                if (fields == null || fields.isEmpty()) {
                    throw new IllegalStateException("更新行缺少已核验值");
                }
                byte[] names = fields.containsKey("companyName") || fields.containsKey("jobTitle")
                        ? digest(decision.fields.get("companyName"), decision.fields.get("jobTitle")) : null;
                requireOne(publications.updateFields(batch.scopeId, publicationId, fields, names), "更新已核验字段");
                versions.add(publicationId);
                fieldSources.put(row.rowNumber, fields.keySet());
            } else if (publicationId == null) {
                publicationId = Objects.requireNonNull(inserted.get(decision.representativeRow), "缺少同批重复的代表行");
            }
            requireOne(publications.insertEvidence(batch.scopeId, publicationId, batch.id, row.rowNumber), "写入来源证据");
            if (row.publicationId == null) {
                requireOne(batches.linkPublishedRow(batch.scopeId, batch.id, row.rowNumber, publicationId), "关联导入行");
            }
        }

        Set<List<String>> registered = new HashSet<>();
        Set<Long> newPublications = new HashSet<>(inserted.values());
        for (Evidence evidence : publications.findEvidenceByBatch(batch.scopeId, batch.id)) {
            for (String field : fieldSources.getOrDefault(evidence.rowNumber, Collections.emptySet())) {
                if (publications.saveFieldSource(batch.scopeId, evidence.publicationId, field, evidence.id) <= 0) {
                    throw new IllegalStateException("字段出处未写入");
                }
            }
            boolean numberAdded = !SourcePolicy.FILE_CHANNEL.equals(policies.get(evidence.sourceId).sourceChannel) && register(evidence, SOURCE_NUMBER, normalizeIdentifier(evidence.sourcePublicationNumber), registered);
            boolean urlAdded = register(evidence, ORIGINAL_URL, normalizeIdentifier(evidence.originalUrl), registered);
            if ((numberAdded || urlAdded) && !newPublications.contains(evidence.publicationId)) {
                versions.add(evidence.publicationId);
            }
        }
        versions.forEach(id -> requireOne(publications.incrementVersion(batch.scopeId, id), "递增招聘发布版本"));
        return inserted.size();
    }

    private boolean register(Evidence evidence, String kind, String value, Set<List<String>> registered) {
        String source = SOURCE_NUMBER.equals(kind) ? Long.toString(evidence.sourceId) : "";
        if (value.isEmpty() || !registered.add(Arrays.asList(kind, source, value))) {
            return false;
        }
        byte[] key = SOURCE_NUMBER.equals(kind) ? digest(source, value) : digest(value);
        Optional<Evidence> existing = identities.findIdentifier(evidence.scopeId, kind, key);
        if (existing.isPresent()) {
            Evidence bound = existing.get();
            boolean exact = SOURCE_NUMBER.equals(kind) ? bound.sourceId == evidence.sourceId
                    && value.equals(normalizeIdentifier(bound.sourcePublicationNumber))
                    : value.equals(normalizeIdentifier(bound.originalUrl));
            if (!exact || bound.publicationId != evidence.publicationId) {
                throw new IllegalStateException("正式发布标识归属与提交决策不一致");
            }
            return false;
        }
        requireOne(identities.insertIdentifier(evidence.scopeId, kind, key, evidence.publicationId, evidence.id), "保存正式发布标识");
        return true;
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
        publication.workCity = fields.get("workCity");
        publication.industryCategory = fields.get("industryCategory");
        publication.education = fields.get("education");
        publication.experience = fields.get("experience");
        publication.salary = fields.get("salary");
        publication.descriptionExcerpt = fields.get("descriptionExcerpt");
        publication.skillRequirements = fields.get("skillRequirements");
        publication.toolRequirements = fields.get("toolRequirements");
        publication.engineeringCapabilities = fields.get("engineeringCapabilities");
        publication.effectiveAt = effectiveAt;
        publication.nameDigest = PublicationMatcher.digest(publication.companyName, publication.jobTitle);
        return publication;
    }

}
