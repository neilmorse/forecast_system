package com.yt.data.service;

import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportQueryService.Page;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
    @Transactional(readOnly = true)
    public Page<PublicationProjection> list(Jwt jwt, long scopeId, int page, int size) {
        ImportQueryService.requirePage(page, size);
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        Map<Long, DisplayPolicy> allowed = policies(scopeId);
        List<PublicationProjection> visible = new ArrayList<>();
        for (Publication publication : publications.findPublications(scopeId)) {
            project(publication, allowed).ifPresent(visible::add);
        }
        visible.sort(Comparator.comparing((PublicationProjection value) -> value.effectiveAt)
                .thenComparingLong(value -> value.id).reversed());
        return ImportQueryService.page(visible, page, size);
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25]
    @Transactional(readOnly = true)
    public PublicationProjection detail(Jwt jwt, long scopeId, long publicationId) {
        authorization.check(jwt, Long.toString(scopeId), QUERY_RESULT);
        return publications.findPublication(scopeId, publicationId)
                .flatMap(publication -> project(publication, policies(scopeId)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private Map<Long, DisplayPolicy> policies(long scopeId) {
        return policies.findDisplayPolicies(scopeId).stream()
                .collect(Collectors.toMap(policy -> policy.sourceId, Function.identity()));
    }

    private Optional<PublicationProjection> project(Publication publication, Map<Long, DisplayPolicy> policies) {
        List<Evidence> evidence = publications.findEffectiveEvidence(publication.scopeId, publication.id);
        if (evidence.isEmpty()) {
            return Optional.empty();
        }
        List<Map<String, String>> sources = new ArrayList<>();
        Map<String, String> fields = Collections.emptyMap();
        for (int i = 0; i < evidence.size(); i++) {
            Evidence item = evidence.get(i);
            DisplayPolicy policy = policies.get(item.sourceId);
            if (policy == null) {
                continue;
            }
            Set<String> allowed = sourcePolicy.displayFields(item.sourceId, policy.displayFields);
            // M1 stores the original evidence with each new publication.
            if (i == 0) {
                fields = projectFields(publication, allowed);
            }
            Map<String, String> source = projectEvidence(item, policy.sourceChannel, allowed);
            if (!source.isEmpty()) {
                sources.add(source);
            }
        }
        return fields.isEmpty() && sources.isEmpty() ? Optional.empty()
                : Optional.of(new PublicationProjection(publication.id, publication.effectiveAt, fields, sources));
    }

    private static Map<String, String> projectFields(Publication p, Set<String> allowed) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("companyName", p.companyName);
        fields.put("jobTitle", p.jobTitle);
        fields.put("publishedOn", p.publishedOn == null ? null : p.publishedOn.toString());
        fields.put("headcount", p.headcount);
        fields.put("region", p.region);
        fields.put("education", p.education);
        fields.put("experience", p.experience);
        fields.put("salary", p.salary);
        fields.put("descriptionExcerpt", p.descriptionExcerpt);
        fields.put("skillRequirements", p.skillRequirements);
        fields.put("toolRequirements", p.toolRequirements);
        fields.put("engineeringCapabilities", p.engineeringCapabilities);
        Map<String, String> visible = SourcePolicy.project(fields, allowed);
        for (String unknown : new String[]{"publishedOn", "headcount"}) {
            if (allowed.contains(unknown)) {
                visible.putIfAbsent(unknown, null);
            }
        }
        return visible;
    }

    private static Map<String, String> projectEvidence(Evidence evidence, String channel, Set<String> allowed) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("sourceChannel", channel);
        fields.put("obtainedAt", evidence.obtainedAt.toInstant(ZoneOffset.UTC).toString());
        fields.put("sourcePublicationNumber", evidence.sourcePublicationNumber);
        fields.put("originalUrl", evidence.originalUrl);
        fields.put("provenance", evidence.provenance);
        return SourcePolicy.project(fields, allowed);
    }

    public static final class PublicationProjection {
        public final long id;
        private final LocalDateTime effectiveAt;
        public final Map<String, String> fields;
        public final List<Map<String, String>> sources;

        private PublicationProjection(long id, LocalDateTime effectiveAt, Map<String, String> fields,
                                      List<Map<String, String>> sources) {
            this.id = id;
            this.effectiveAt = effectiveAt;
            this.fields = fields;
            this.sources = sources;
        }
    }
}
