package com.yt.data.parse;

import com.yt.data.service.SourcePolicy;
import org.springframework.util.StringUtils;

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

    static void putMappedCell(Map<String, String> fields, String header, String target, String value) {
        if (target == null) return;
        if ("skillRequirements".equals(target) && "任职要求".equals(StringUtils.trimWhitespace(header))) {
            value = SourcePolicy.fileDescription(value);
            if (isBlank(value)) return;
        }
        fields.put(target, value);
    }

    public static boolean isBlank(String value) {
        // Keep the existing trim-empty cells and also recognize Unicode spaces.
        return value == null || value.codePoints().allMatch(c -> c <= ' ' || Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    public ImportRow withSourceDefaults(Map<String, String> defaults) {
        if (defaults.isEmpty()) return this;
        Map<String, String> merged = new LinkedHashMap<>(fields);
        defaults.forEach((field, value) -> {
            if (isBlank(merged.get(field))) merged.put(field, value);
        });
        return new ImportRow(rowNumber, merged);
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
