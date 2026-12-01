package com.yt.data.service;

import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import com.yt.data.parse.ImportRow;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

final class PublicationMatcher {
    static final String POSSIBLE_DUPLICATE = "POSSIBLE_DUPLICATE";
    static final String MISSING_PUBLICATION_IDENTIFIERS = "MISSING_PUBLICATION_IDENTIFIERS";

    // Implements: [REQ-02] [AC-19] [AC-20] [INV-01] [INV-03]. The row has passed validation and retention checks.
    Match match(long scopeId, long sourceId, ImportRow row, Collection<Evidence> identifierEvidence,
                Collection<Publication> visibleCandidates) {
        Map<String, String> fields = row.getFields();
        String number = normalizeIdentifier(fields.get("sourcePublicationNumber"));
        String url = normalizeIdentifier(fields.get("originalUrl"));
        Set<Long> numberMatches = new LinkedHashSet<>();
        Set<Long> urlMatches = new LinkedHashSet<>();
        for (Evidence evidence : identifierEvidence) {
            if (evidence.scopeId != scopeId) {
                continue;
            }
            if (evidence.sourceId == sourceId && matchesIdentifier(number, evidence.sourcePublicationNumber)) {
                numberMatches.add(evidence.publicationId);
            }
            if (matchesIdentifier(url, evidence.originalUrl)) {
                urlMatches.add(evidence.publicationId);
            }
        }

        String companyName = fields.get("companyName").trim();
        String jobTitle = fields.get("jobTitle").trim();
        Set<Long> candidateIds = new LinkedHashSet<>();
        for (Publication candidate : visibleCandidates) {
            if (candidate.scopeId == scopeId && companyName.equals(candidate.companyName.trim())
                    && jobTitle.equals(candidate.jobTitle.trim())) {
                candidateIds.add(candidate.id);
            }
        }

        List<String> warnings = new ArrayList<>(2);
        if (number.isEmpty() && url.isEmpty()) {
            warnings.add(MISSING_PUBLICATION_IDENTIFIERS);
        }
        if (numberMatches.isEmpty() && urlMatches.isEmpty() && !candidateIds.isEmpty()) {
            warnings.add(POSSIBLE_DUPLICATE);
        }
        return new Match(numberMatches, urlMatches, candidateIds, warnings);
    }

    private static boolean matchesIdentifier(String identifier, String candidate) {
        return !identifier.isEmpty() && identifier.equals(normalizeIdentifier(candidate));
    }

    static String normalizeIdentifier(String value) {
        return value == null ? "" : value.trim();
    }

    // Implements: [AC-19] [AC-20] [AC-23], length-prefixed UTF-8 digest input in the database design.
    static byte[] digest(String... parts) {
        MessageDigest digest = ImportPreviewService.sha256();
        for (String part : parts) {
            byte[] bytes = part.trim().getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        return digest.digest();
    }

    static final class Match {
        private final Set<Long> sourcePublicationNumberMatches;
        private final Set<Long> originalUrlMatches;
        private final Set<Long> candidatePublicationIds;
        private final List<String> warnings;

        private Match(Set<Long> sourcePublicationNumberMatches, Set<Long> originalUrlMatches,
                      Set<Long> candidatePublicationIds, List<String> warnings) {
            this.sourcePublicationNumberMatches = Collections.unmodifiableSet(sourcePublicationNumberMatches);
            this.originalUrlMatches = Collections.unmodifiableSet(originalUrlMatches);
            this.candidatePublicationIds = Collections.unmodifiableSet(candidatePublicationIds);
            this.warnings = Collections.unmodifiableList(warnings);
        }

        Set<Long> getSourcePublicationNumberMatches() {
            return sourcePublicationNumberMatches;
        }

        Set<Long> getOriginalUrlMatches() {
            return originalUrlMatches;
        }

        Set<Long> getCandidatePublicationIds() {
            return candidatePublicationIds;
        }

        // Implements: [AC-19] [INV-03]. A publication is confirmed only when the reliable identifiers resolve to one ID.
        Optional<Long> getPublicationId() {
            Set<Long> matchedPublications = new LinkedHashSet<>(sourcePublicationNumberMatches);
            matchedPublications.addAll(originalUrlMatches);
            return matchedPublications.size() == 1 ? Optional.of(matchedPublications.iterator().next()) : Optional.empty();
        }

        List<String> getWarnings() {
            return warnings;
        }
    }
}
