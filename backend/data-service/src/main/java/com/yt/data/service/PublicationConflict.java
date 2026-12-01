package com.yt.data.service;

import com.yt.data.service.ImportBatchVisibility.Issue;
import com.yt.data.service.PublicationMatcher.Match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class PublicationConflict {
    static final String DUPLICATE_CONTENT_CONFLICT = "DUPLICATE_CONTENT_CONFLICT";

    // Implements: [AC-19] [AC-26] [INV-03] [INV-07]. Group only validated rows from one authorization scope.
    List<Group> group(List<Entry> entries) {
        List<Entry> ordered = new ArrayList<>(entries);
        ordered.sort(Comparator.comparingInt(entry -> entry.rowNumber));
        int[] parents = new int[ordered.size()];
        Map<String, Integer> firstByIdentifier = new HashMap<>();
        for (int index = 0; index < ordered.size(); index++) {
            Entry entry = ordered.get(index);
            parents[index] = index;
            if (hasIdentifier(entry.sourcePublicationNumber)) {
                join(parents, firstByIdentifier, index, "number:" + entry.sourceId + ":" + entry.sourcePublicationNumber.trim());
            }
            if (hasIdentifier(entry.originalUrl)) {
                join(parents, firstByIdentifier, index, "url:" + entry.originalUrl.trim());
            }
            for (Long publicationId : matches(entry)) {
                join(parents, firstByIdentifier, index, "publication:" + publicationId);
            }
        }
        Map<Integer, List<Entry>> rowsByGroup = new LinkedHashMap<>();
        for (int index = 0; index < ordered.size(); index++) {
            rowsByGroup.computeIfAbsent(root(parents, index), ignored -> new ArrayList<>()).add(ordered.get(index));
        }
        List<Group> groups = new ArrayList<>();
        rowsByGroup.values().forEach(rows -> groups.add(check(rows)));
        return groups;
    }

    private static boolean hasIdentifier(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static Set<Long> matches(Entry entry) {
        Set<Long> publications = new LinkedHashSet<>(entry.match.getSourcePublicationNumberMatches());
        publications.addAll(entry.match.getOriginalUrlMatches());
        return publications;
    }

    private static int root(int[] parents, int index) {
        while (parents[index] != index) {
            parents[index] = parents[parents[index]];
            index = parents[index];
        }
        return index;
    }

    private static void join(int[] parents, Map<String, Integer> firstByIdentifier, int index, String key) {
        Integer first = firstByIdentifier.putIfAbsent(key, index);
        if (first != null) {
            parents[root(parents, index)] = root(parents, first);
        }
    }

    private static Group check(List<Entry> entries) {
        Set<Long> publications = new LinkedHashSet<>();
        Set<String> fields = new LinkedHashSet<>();
        entries.forEach(entry -> {
            publications.addAll(matches(entry));
            fields.addAll(entry.fields.keySet());
        });
        Set<String> differences = new LinkedHashSet<>();
        Map<String, String> first = entries.get(0).fields;
        for (String field : fields) {
            if (entries.stream().anyMatch(entry -> !Objects.equals(first.get(field), entry.fields.get(field)))) {
                differences.add(field);
            }
        }
        List<Issue> issues = new ArrayList<>();
        for (Entry entry : entries) {
            if (publications.size() > 1) {
                String message = "发布标识指向不同的招聘发布，请核对源文件";
                if (hasIdentifier(entry.sourcePublicationNumber)) {
                    issues.add(issue(entry, "sourcePublicationNumber", message));
                }
                if (hasIdentifier(entry.originalUrl)) {
                    issues.add(issue(entry, "originalUrl", message));
                }
            }
            differences.forEach(field -> issues.add(issue(entry, field, "同批同次发布的字段内容冲突，请核对源文件")));
        }
        Optional<Long> publication = publications.size() == 1 ? Optional.of(publications.iterator().next()) : Optional.empty();
        return new Group(entries, publication, issues);
    }

    private static Issue issue(Entry entry, String field, String message) {
        Issue issue = new Issue();
        issue.rowNumber = entry.rowNumber;
        issue.severity = "ERROR";
        issue.code = DUPLICATE_CONTENT_CONFLICT;
        issue.field = field;
        issue.message = message;
        return issue;
    }

    static final class Entry {
        final int rowNumber;
        final long sourceId;
        final String sourcePublicationNumber;
        final String originalUrl;
        final Map<String, String> fields;
        final Match match;

        Entry(int rowNumber, long sourceId, String sourcePublicationNumber, String originalUrl,
              Map<String, String> fields, Match match) {
            this.rowNumber = rowNumber;
            this.sourceId = sourceId;
            this.sourcePublicationNumber = sourcePublicationNumber;
            this.originalUrl = originalUrl;
            this.fields = fields;
            this.match = match;
        }
    }

    static final class Group {
        final List<Entry> entries;
        final Optional<Long> publicationId;
        final List<Issue> issues;

        Group(List<Entry> entries, Optional<Long> publicationId, List<Issue> issues) {
            this.entries = entries;
            this.publicationId = publicationId;
            this.issues = issues;
        }
    }
}
