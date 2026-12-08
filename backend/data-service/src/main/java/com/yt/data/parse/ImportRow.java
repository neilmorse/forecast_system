package com.yt.data.parse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Implements: [REQ-02] [AC-02] [AC-18]
public final class ImportRow {
    private static final List<String> ANALYSIS_FIELDS = Arrays.asList(
            "workCity", "industryCategory", "skillRequirements", "publishedOn");
    private final int rowNumber;
    private final Map<String, String> fields;

    public ImportRow(int rowNumber, Map<String, String> fields) {
        this.rowNumber = rowNumber;
        this.fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public static boolean isBlank(String value) {
        // Keep the existing trim-empty cells and also recognize Unicode spaces.
        return value == null || value.codePoints().allMatch(c -> c <= ' ' || Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public Map<String, String> getFields() {
        return fields;
    }

    // Implements: [AC-24] [AC-29]. Assess the validated input before its values are projected.
    public List<String> missingAnalysisFields(Set<String> retainFields, Set<String> displayFields) {
        List<String> missing = new ArrayList<>();
        for (String field : ANALYSIS_FIELDS) {
            if (!fields.containsKey(field) && retainFields.contains(field) && displayFields.contains(field)) {
                missing.add(field);
            }
        }
        return missing;
    }
}
