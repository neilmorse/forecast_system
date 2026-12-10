package com.yt.data.service;

import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.PublicationIdentityMapper;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.parse.ImportRow;
import com.yt.data.service.ImportBatchVisibility.Issue;
import com.yt.data.service.PublicationConflict.Entry;
import com.yt.data.service.PublicationConflict.Group;
import com.yt.data.service.PublicationMatcher.Match;
import com.yt.data.service.PublicationQueryService.PublicationProjection;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yt.data.mapper.PublicationIdentityMapper.ORIGINAL_URL;
import static com.yt.data.mapper.PublicationIdentityMapper.SOURCE_NUMBER;
import static com.yt.data.service.ImportPreviewService.issue;
import static com.yt.data.service.PublicationConflict.DUPLICATE_CONTENT_CONFLICT;
import static com.yt.data.service.PublicationMatcher.MISSING_PUBLICATION_IDENTIFIERS;
import static com.yt.data.service.PublicationMatcher.POSSIBLE_DUPLICATE;
import static com.yt.data.service.PublicationMatcher.digest;
import static com.yt.data.service.PublicationMatcher.normalizeIdentifier;

@Component
final class ReviewPreview {
    private final PublicationIdentityMapper identities;
    private final PublicationMapper publications;
    private final PublicationQueryService publicationQueries;
    private final SourcePolicy sourcePolicy;
    private final PublicationMatcher matcher = new PublicationMatcher();
    private final PublicationConflict conflicts = new PublicationConflict();

    ReviewPreview(PublicationIdentityMapper identities, PublicationMapper publications,
                  PublicationQueryService publicationQueries, SourcePolicy sourcePolicy) {
        this.identities = identities;
        this.publications = publications;
        this.publicationQueries = publicationQueries;
        this.sourcePolicy = sourcePolicy;
    }

    // Implements: [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-26]. The caller holds the scope lock.
    void decide(long scopeId, List<PreparedRow> rows) {
        List<PreparedRow> valid = rows.stream().filter(row -> row.issues.isEmpty()).collect(Collectors.toList());
        if (valid.isEmpty()) {
            return;
        }
        Map<Long, DisplayPolicy> policies = publicationQueries.policies(scopeId);
        Map<Long, Publication> existing = new HashMap<>();
        Map<Long, Optional<PublicationProjection>> projections = new HashMap<>();
        Map<String, List<Evidence>> unbound = unboundEvidence(scopeId);
        Map<Integer, PreparedRow> byNumber = new LinkedHashMap<>();
        List<Entry> entries = new ArrayList<>();
        for (PreparedRow prepared : valid) {
            Row row = prepared.row;
            prepared.visibleName = canDisplayName(policies.get(row.sourceId));
            DisplayPolicy policy = policies.get(row.sourceId);
            String qualifiedNumber = policy != null && SourcePolicy.FILE_CHANNEL.equals(policy.sourceChannel) ? null : row.sourcePublicationNumber;
            List<Evidence> evidence = identifierEvidence(prepared, unbound, qualifiedNumber);
            if (!prepared.issues.isEmpty()) {
                continue;
            }
            Map<String, String> input = new LinkedHashMap<>(prepared.fields);
            input.put("sourcePublicationNumber", qualifiedNumber);
            input.put("originalUrl", row.originalUrl);
            List<Publication> candidates = prepared.visibleName ? visibleCandidates(scopeId, prepared.name(), policies,
                    projections) : Collections.emptyList();
            Match match = matcher.match(scopeId, row.sourceId, new ImportRow(row.rowNumber, input), evidence, candidates);
            for (Set<Long> matches : Arrays.asList(match.getSourcePublicationNumberMatches(), match.getOriginalUrlMatches())) {
                for (long publicationId : matches) {
                    Publication publication = existing.computeIfAbsent(publicationId, id -> publications.findPublication(scopeId, id)
                            .orElseThrow(() -> new IllegalStateException("发布标识关联的招聘发布不存在")));
                    if (!projection(publication, policies, projections).isPresent()) {
                        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问");
                    }
                }
            }
            entries.add(new Entry(row.rowNumber, row.sourceId, qualifiedNumber, row.originalUrl,
                    prepared.fields, match));
            byNumber.put(row.rowNumber, prepared);
        }

        Set<List<String>> earlierNames = new HashSet<>();
        for (Group group : conflicts.group(entries)) {
            for (Issue problem : group.issues) {
                byNumber.get(problem.rowNumber).issues.add(issue(problem.code, problem.field, problem.message, null));
            }
            if (group.issues.isEmpty()) {
                decideGroup(group, byNumber, existing, earlierNames, policies);
            }
        }
    }

    private List<Publication> visibleCandidates(long scopeId, List<String> names, Map<Long, DisplayPolicy> policies,
                                                Map<Long, Optional<PublicationProjection>> projections) {
        return identities.findNameCandidates(scopeId, digest(names.get(0), names.get(1))).stream()
                .filter(candidate -> names.get(0).equals(candidate.companyName.trim()) && names.get(1).equals(candidate.jobTitle.trim()))
                .filter(candidate -> projection(candidate, policies, projections).map(view ->
                        view.fields.containsKey("companyName") && view.fields.containsKey("jobTitle")).orElse(false))
                .collect(Collectors.toList());
    }

    private Optional<PublicationProjection> projection(Publication publication, Map<Long, DisplayPolicy> policies,
                                                       Map<Long, Optional<PublicationProjection>> projections) {
        return projections.computeIfAbsent(publication.id, id -> publicationQueries.project(publication, policies));
    }

    private boolean canDisplayName(DisplayPolicy policy) {
        return policy != null && sourcePolicy.displayFields(policy.sourceId, policy.displayFields)
                .containsAll(Arrays.asList("companyName", "jobTitle"));
    }

    private Map<String, List<Evidence>> unboundEvidence(long scopeId) {
        Map<String, List<Evidence>> index = new HashMap<>();
        for (Evidence evidence : identities.findUnboundEvidence(scopeId)) {
            String number = normalizeIdentifier(evidence.sourcePublicationNumber);
            String url = normalizeIdentifier(evidence.originalUrl);
            if (!number.isEmpty()) {
                index.computeIfAbsent(SOURCE_NUMBER + ":" + evidence.sourceId + ":" + number, key -> new ArrayList<>()).add(evidence);
            }
            if (!url.isEmpty()) {
                index.computeIfAbsent(ORIGINAL_URL + ":" + url, key -> new ArrayList<>()).add(evidence);
            }
        }
        return index;
    }

    private List<Evidence> identifierEvidence(PreparedRow prepared, Map<String, List<Evidence>> unbound, String qualifiedNumber) {
        Row row = prepared.row;
        List<Evidence> found = new ArrayList<>();
        String number = normalizeIdentifier(qualifiedNumber);
        String url = normalizeIdentifier(row.originalUrl);
        if (!number.isEmpty()) {
            identities.findIdentifier(row.scopeId, SOURCE_NUMBER, digest(Long.toString(row.sourceId), number)).ifPresent(item -> {
                if (row.sourceId == item.sourceId && number.equals(normalizeIdentifier(item.sourcePublicationNumber))) {
                    found.add(item);
                } else {
                    prepared.issues.add(digestConflict("sourcePublicationNumber"));
                }
            });
            found.addAll(unbound.getOrDefault(SOURCE_NUMBER + ":" + row.sourceId + ":" + number, Collections.emptyList()));
        }
        if (!url.isEmpty()) {
            identities.findIdentifier(row.scopeId, ORIGINAL_URL, digest(url)).ifPresent(item -> {
                if (url.equals(normalizeIdentifier(item.originalUrl))) {
                    found.add(item);
                } else {
                    prepared.issues.add(digestConflict("originalUrl"));
                }
            });
            found.addAll(unbound.getOrDefault(ORIGINAL_URL + ":" + url, Collections.emptyList()));
        }
        return found;
    }

    private void decideGroup(Group group, Map<Integer, PreparedRow> byNumber, Map<Long, Publication> existing,
                             Set<List<String>> earlierNames, Map<Long, DisplayPolicy> policies) {
        Publication publication = group.publicationId.map(id -> Objects.requireNonNull(existing.get(id),
                "缺少可靠标识命中的招聘发布")).orElse(null);
        PreparedRow first = byNumber.get(group.entries.get(0).rowNumber);
        if (publication == null) {
            first.row.action = "INSERT";
        } else {
            PublicationChanges changes = PublicationChanges.compare(PublicationQueryService.publicationFields(publication), first.fields);
            first.row.action = changes.action();
            saveDifferences(first, publication, changes, policies);
        }
        boolean sameName = first.visibleName && !earlierNames.add(first.name());
        for (Entry entry : group.entries) {
            PreparedRow prepared = byNumber.get(entry.rowNumber);
            if (prepared != first) {
                prepared.row.action = "SKIP";
            }
            prepared.row.publicationId = group.publicationId.orElse(null);
            prepared.representativeRow = first.row.rowNumber;
            prepared.snapshot = snapshot(entry, publication);
            entry.match.getWarnings().forEach(code -> warn(prepared, code));
        }
        if (sameName && publication == null && !group.entries.get(0).match.getWarnings().contains(POSSIBLE_DUPLICATE)) {
            warn(first, POSSIBLE_DUPLICATE);
        }
    }

    private void saveDifferences(PreparedRow first, Publication publication, PublicationChanges changes,
                                 Map<Long, DisplayPolicy> policies) {
        if (changes.changes.isEmpty()) {
            return;
        }
        Map<String, Long> fieldSources = publications.findFieldSources(publication.scopeId, publication.id).stream()
                .collect(Collectors.toMap(source -> source.field, source -> source.evidenceId));
        List<Evidence> evidence = publications.findEffectiveEvidence(publication.scopeId, publication.id);
        Map<Long, Evidence> byId = evidence.stream().collect(Collectors.toMap(item -> item.id, item -> item));
        for (PublicationChanges.Change value : changes.changes) {
            FieldChange change = new FieldChange();
            change.scopeId = publication.scopeId;
            change.rowNumber = first.row.rowNumber;
            change.field = value.field;
            change.proposedValue = value.proposedValue;
            if (value.previousValue != null) {
                // M1 populated business fields from the first committed source evidence.
                Long evidenceId = fieldSources.get(value.field);
                Evidence previous = evidenceId == null ? evidence.stream().findFirst().orElse(null) : byId.get(evidenceId);
                if (previous == null) {
                    throw new IllegalStateException("招聘发布缺少旧值的来源证据");
                }
                sourcePolicy.requireRetainField(policies.get(previous.sourceId), value.field);
                change.previousEvidenceId = previous.id;
                change.previousValue = value.previousValue;
            }
            first.changes.add(change);
        }
    }

    private static Map<String, Object> snapshot(Entry entry, Publication publication) {
        List<Map<String, Object>> identifiers = new ArrayList<>(2);
        String number = normalizeIdentifier(entry.sourcePublicationNumber);
        String url = normalizeIdentifier(entry.originalUrl);
        if (!number.isEmpty()) {
            identifiers.add(identifierSnapshot(SOURCE_NUMBER, digest(Long.toString(entry.sourceId), number),
                    entry.match.getSourcePublicationNumberMatches()));
        }
        if (!url.isEmpty()) {
            identifiers.add(identifierSnapshot(ORIGINAL_URL, digest(url), entry.match.getOriginalUrlMatches()));
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("identifiers", identifiers);
        snapshot.put("publicationId", publication == null ? null : publication.id);
        snapshot.put("recordVersion", publication == null ? null : publication.recordVersion);
        snapshot.put("candidatePublicationIds", entry.match.getCandidatePublicationIds());
        return snapshot;
    }

    private static Map<String, Object> identifierSnapshot(String kind, byte[] digest, Set<Long> matches) {
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte value : digest) {
            hex.append(Character.forDigit(value >>> 4 & 0xf, 16)).append(Character.forDigit(value & 0xf, 16));
        }
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("kind", kind);
        snapshot.put("digest", hex.toString());
        snapshot.put("publicationId", matches.stream().findFirst().orElse(null));
        return snapshot;
    }

    private static Map<String, Object> digestConflict(String field) {
        return issue(DUPLICATE_CONTENT_CONFLICT, field, "发布标识无法按完整值核对，请核对源文件", null);
    }

    private static void warn(PreparedRow prepared, String code) {
        String message = MISSING_PUBLICATION_IDENTIFIERS.equals(code) ? "缺少可靠发布标识，无法可靠判断跨文件重复"
                : "存在企业和岗位同名的招聘发布，请核对出处";
        Map<String, Object> warning = issue(code, null, message, null);
        warning.put("severity", "WARNING");
        prepared.issues.add(warning);
    }

    static final class PreparedRow {
        final Row row;
        final Map<String, String> fields;
        final List<Map<String, Object>> issues;
        final List<FieldChange> changes = new ArrayList<>();
        boolean visibleName;
        int representativeRow;
        Map<String, Object> snapshot;

        PreparedRow(Row row, Map<String, String> fields, List<Map<String, Object>> issues) {
            this.row = row;
            this.fields = fields;
            this.issues = issues;
        }

        List<String> name() {
            return Arrays.asList(fields.get("companyName").trim(), fields.get("jobTitle").trim());
        }
    }
}
