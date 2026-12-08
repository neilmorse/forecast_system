package com.yt.data.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class PublicationChanges {
    private static final List<String> BUSINESS_FIELDS = Arrays.asList("companyName", "jobTitle", "publishedOn",
            "headcount", "region", "workCity", "industryCategory", "education", "experience", "salary",
            "descriptionExcerpt", "skillRequirements", "toolRequirements", "engineeringCapabilities");
    final List<Change> changes;

    private PublicationChanges(List<Change> changes) {
        this.changes = Collections.unmodifiableList(changes);
    }

    // Implements: [AC-19] [AC-21] [AC-22] [AC-29] [INV-07]. Callers pass the incoming retention projection.
    static PublicationChanges compare(Map<String, String> current, Map<String, String> proposed) {
        List<Change> changes = new ArrayList<>();
        for (String field : BUSINESS_FIELDS) {
            String proposedValue = proposed.get(field);
            String previous = current.get(field);
            if (proposedValue != null && !proposedValue.trim().isEmpty() && !Objects.equals(previous, proposedValue)) {
                changes.add(new Change(field, previous, proposedValue));
            }
        }
        return new PublicationChanges(changes);
    }

    String action() {
        return changes.isEmpty() ? "SKIP" : "UPDATE";
    }

    static final class Change {
        final String field;
        final String previousValue;
        final String proposedValue;

        Change(String field, String previousValue, String proposedValue) {
            this.field = field;
            this.previousValue = previousValue;
            this.proposedValue = proposedValue;
        }
    }
}
