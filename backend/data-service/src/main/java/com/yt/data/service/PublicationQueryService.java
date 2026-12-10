package com.yt.data.service;

import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.FieldSource;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportQueryService.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;

@Service
public class PublicationQueryService {
    private final AuthorizationClient authorization;
    private final PublicationMapper publications;
    private final SourcePolicyMapper policies;
    private final SourcePolicy sourcePolicy;

    public PublicationQueryService(AuthorizationClient authorization, PublicationMapper publications,
                                   SourcePolicyMapper policies, SourcePolicy sourcePolicy) {
        this.authorization = authorization;
        this.publications = publications;
        this.policies = policies;
        this.sourcePolicy = sourcePolicy;
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25]
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Page<PublicationProjection> list(Jwt jwt, long scopeId, int page, int size) {
        ImportQueryService.requirePage(page, size);
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        Map<Long, DisplayPolicy> allowed = policies(scopeId);
        // Validate configured codes before SQL uses them to exclude publications.
        allowed.values().forEach(policy -> sourcePolicy.displayFields(policy.sourceId, policy.displayFields));
        long total = publications.countVisible(scopeId);
        long offset = (page - 1L) * size;
        if (offset >= total) {
            return new Page<>(Collections.emptyList(), page, size, total);
        }
        List<Long> ids = publications.findVisibleIds(scopeId, offset, size);
        return new Page<>(projectPage(scopeId, ids, allowed, true, Collections.emptySet()), page, size, total);
    }

    List<PublicationProjection> projectPage(long scopeId, List<Long> ids, Map<Long, DisplayPolicy> allowed, boolean requireVisible, Set<Long> excludedEvidence) {
        Map<Long, List<Evidence>> evidence = publications.findPageEvidence(scopeId, ids).stream()
                .collect(Collectors.groupingBy(item -> item.publicationId));
        Map<Long, List<FieldSource>> sources = publications.findPageFieldSources(scopeId, ids).stream()
                .collect(Collectors.groupingBy(item -> item.publicationId));
        List<PublicationProjection> items = new ArrayList<>();
        for (Publication publication : publications.findPagePublications(scopeId, ids)) {
            Optional<PublicationProjection> projected = project(publication, allowed, evidence.getOrDefault(publication.id, Collections.emptyList()),
                    sources.getOrDefault(publication.id, Collections.emptyList()), excludedEvidence);
            if (requireVisible && !projected.isPresent()) throw new IllegalStateException("分页可见性与招聘发布投影不一致");
            projected.ifPresent(items::add);
        }
        return items;
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25]
    @Transactional(readOnly = true)
    public PublicationProjection detail(Jwt jwt, long scopeId, long publicationId) {
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        return publications.findPublication(scopeId, publicationId)
                .flatMap(publication -> project(publication, policies(scopeId)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    Map<Long, DisplayPolicy> policies(long scopeId) {
        return policies.findDisplayPolicies(scopeId).stream()
                .collect(Collectors.toMap(policy -> policy.sourceId, Function.identity()));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<PublicationProjection> modelEvidence(long scopeId, long publicationId) {
        Map<Long, DisplayPolicy> allowed = policies.modelPolicies(scopeId).stream()
                .collect(Collectors.toMap(policy -> policy.sourceId, Function.identity()));
        return publications.findPublication(scopeId, publicationId).flatMap(row -> project(row, allowed));
    }

    public boolean isVisible(long scopeId, long publicationId, Map<Long, DisplayPolicy> policies) {
        return publications.findPublication(scopeId, publicationId).flatMap(publication -> project(publication, policies)).isPresent();
    }

    Optional<PublicationProjection> project(Publication publication, Map<Long, DisplayPolicy> policies) {
        return project(publication, policies, publications.findEffectiveEvidence(publication.scopeId, publication.id),
                publications.findFieldSources(publication.scopeId, publication.id), Collections.emptySet());
    }

    private Optional<PublicationProjection> project(Publication publication, Map<Long, DisplayPolicy> policies,
                                                    List<Evidence> evidence, List<FieldSource> fieldSources, Set<Long> excludedEvidence) {
        if (evidence.isEmpty()) {
            return Optional.empty();
        }
        List<Map<String, String>> sources = new ArrayList<>();
        Map<Long, Set<String>> fieldsByEvidence = new LinkedHashMap<>();
        for (Evidence item : evidence) {
            if (excludedEvidence.contains(item.id)) continue;
            DisplayPolicy policy = policies.get(item.sourceId);
            if (policy == null) {
                continue;
            }
            Set<String> allowed = sourcePolicy.displayFields(item.sourceId, policy.displayFields);
            fieldsByEvidence.put(item.id, allowed);
            Map<String, String> source = projectEvidence(item, policy.sourceChannel, allowed);
            if (!source.isEmpty()) {
                sources.add(source);
            }
        }
        // Implements: [AC-21] [AC-24] [INV-01]. M1 fields without an association retain their original evidence.
        Map<String, Long> fieldEvidence = fieldSources.stream()
                .collect(Collectors.toMap(source -> source.field, source -> source.evidenceId));
        Map<String, String> fields = new LinkedHashMap<>();
        publicationFields(publication).forEach((field, value) -> {
            long evidenceId = fieldEvidence.getOrDefault(field, evidence.get(0).id);
            if (fieldsByEvidence.getOrDefault(evidenceId, Collections.emptySet()).contains(field)
                    && (value != null || "publishedOn".equals(field) || "headcount".equals(field))) {
                fields.put(field, value);
            }
        });
        return fields.isEmpty() && sources.isEmpty() ? Optional.empty()
                : Optional.of(new PublicationProjection(publication.id, publication.recordVersion, fields, sources));
    }

    static Map<String, String> publicationFields(Publication p) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("companyName", p.companyName);
        fields.put("jobTitle", p.jobTitle);
        fields.put("publishedOn", p.publishedOn == null ? null : p.publishedOn.toString());
        fields.put("headcount", p.headcount);
        fields.put("region", p.region);
        fields.put("workCity", p.workCity);
        fields.put("industryCategory", p.industryCategory);
        fields.put("education", p.education);
        fields.put("experience", p.experience);
        fields.put("salary", p.salary);
        fields.put("descriptionExcerpt", p.descriptionExcerpt);
        fields.put("skillRequirements", p.skillRequirements);
        fields.put("toolRequirements", p.toolRequirements);
        fields.put("engineeringCapabilities", p.engineeringCapabilities);
        return fields;
    }

    private static Map<String, String> projectEvidence(Evidence evidence, String channel, Set<String> allowed) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("sourceChannel", channel);
        if (evidence.obtainedAt != null) fields.put("obtainedAt", evidence.obtainedAt.toInstant(ZoneOffset.UTC).toString());
        fields.put("sourcePublicationNumber", evidence.sourcePublicationNumber);
        fields.put("originalUrl", evidence.originalUrl);
        fields.put("provenance", evidence.provenance);
        return SourcePolicy.project(fields, allowed);
    }

    public static final class PublicationProjection {
        public final long id;
        final long version;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;

        private PublicationProjection(long id, long version, Map<String, String> fields,
                                      List<Map<String, String>> sources) {
            this.id = id;
            this.version = version;
            this.fields = fields;
            this.sources = sources;
        }
    }
}
