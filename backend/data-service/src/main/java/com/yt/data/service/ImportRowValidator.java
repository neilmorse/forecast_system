package com.yt.data.service;

import com.yt.data.parse.ImportRow;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class ImportRowValidator {
    private static final String INVALID_FIELD = "INVALID_FIELD";
    private static final String MISSING_REQUIRED_MAPPING = "MISSING_REQUIRED_MAPPING";
    private static final String MISSING_PROVENANCE = "MISSING_PROVENANCE";
    private static final String OBTAINED_AT = "obtainedAt";
    private static final String PUBLISHED_ON = "publishedOn";
    private static final String HEADCOUNT = "headcount";
    private static final String ORIGINAL_URL = "originalUrl";
    private static final String PROVENANCE = "provenance";
    private static final Pattern POSITIVE_HEADCOUNT = Pattern.compile("0*([1-9][0-9]*)");

    // Implements: [REQ-02] [AC-18] [AC-28]. Validate the file mapping before its logical rows.
    public List<Validation> validateMappedRows(Collection<String> targets, List<ImportRow> rows) {
        List<Issue> missing = requiredFieldIssues(targets, null);
        if (!missing.isEmpty()) {
            throw new MissingRequiredMapping(missing);
        }
        List<Validation> results = new ArrayList<>(rows.size());
        for (ImportRow row : rows) {
            results.add(validate(row));
        }
        return results;
    }

    public static final class MissingRequiredMapping extends RuntimeException {
        public final List<Issue> issues;

        private MissingRequiredMapping(List<Issue> issues) {
            super("缺少必要映射");
            this.issues = Collections.unmodifiableList(issues);
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-18]
    public Validation validate(ImportRow row) {
        int rowNumber = row.getRowNumber();
        Map<String, String> fields = new LinkedHashMap<>();
        row.getFields().forEach((field, value) -> {
            if (value != null && !value.trim().isEmpty()) {
                fields.put(field, value);
            }
        });

        // Implements: [AC-27] [AC-29]. The synthetic region does not identify a work city.
        if ("华东".equals(StringUtils.trimWhitespace(fields.get("workCity")))) {
            fields.remove("workCity");
        }
        List<Issue> issues = requiredFieldIssues(fields.keySet(), rowNumber);
        validateHeadcount(issues, rowNumber, fields);
        validateDates(issues, rowNumber, fields);

        return new Validation(new ImportRow(rowNumber, fields), issues);
    }

    // Implements: [AC-18] [AC-28]. The same requirements apply to the mapping and each row.
    private static List<Issue> requiredFieldIssues(Collection<String> present, Integer rowNumber) {
        List<Issue> issues = new ArrayList<>();
        requireField(issues, rowNumber, present, "companyName", "企业名称");
        requireField(issues, rowNumber, present, "jobTitle", "岗位名称");
        requireField(issues, rowNumber, present, "sourceChannel", "来源渠道");
        requireField(issues, rowNumber, present, OBTAINED_AT, "取得时间");
        if (!present.contains(ORIGINAL_URL) && !present.contains(PROVENANCE)) {
            issues.add(new Issue(rowNumber, rowNumber == null ? MISSING_REQUIRED_MAPPING : MISSING_PROVENANCE,
                    Arrays.asList(ORIGINAL_URL, PROVENANCE), rowNumber == null
                    ? "至少映射原始链接或出处之一" : "至少填写原始链接或出处之一"));
        }
        return issues;
    }

    private static void requireField(List<Issue> issues, Integer rowNumber, Collection<String> present,
                                     String field, String label) {
        if (!present.contains(field)) {
            issues.add(new Issue(rowNumber, rowNumber == null ? MISSING_REQUIRED_MAPPING : INVALID_FIELD,
                    Collections.singletonList(field), rowNumber == null ? "缺少" + label + "映射" : label + "必填"));
        }
    }

    private static void validateHeadcount(List<Issue> issues, int rowNumber, Map<String, String> fields) {
        String headcount = fields.get(HEADCOUNT);
        if (headcount == null) {
            return;
        }
        Matcher positive = POSITIVE_HEADCOUNT.matcher(headcount.trim());
        if (positive.matches()) {
            fields.put(HEADCOUNT, positive.group(1));
        } else {
            issues.add(invalidField(rowNumber, HEADCOUNT, "招聘人数须为正整数或留空"));
        }
    }

    private static void validateDates(List<Issue> issues, int rowNumber, Map<String, String> fields) {
        String obtainedAt = fields.get(OBTAINED_AT);
        if (obtainedAt != null) {
            try {
                OffsetDateTime.parse(obtainedAt.trim());
                fields.put(OBTAINED_AT, obtainedAt.trim());
            } catch (DateTimeParseException failure) {
                issues.add(invalidField(rowNumber, OBTAINED_AT, "取得时间须为带偏移的 ISO 8601 时间"));
            }
        }
        String publishedOn = fields.get(PUBLISHED_ON);
        if (publishedOn != null) {
            String date = publishedOn.trim();
            if (isCalendarDate(date)) {
                fields.put(PUBLISHED_ON, date);
            } else {
                issues.add(invalidField(rowNumber, PUBLISHED_ON, "原始发布日期须为有效的 YYYY-MM-DD 日期"));
            }
        }
    }

    private static boolean isCalendarDate(String date) {
        if (date.length() != 10) {
            return false;
        }
        try {
            return LocalDate.parse(date).getYear() > 0;
        } catch (DateTimeParseException failure) {
            return false;
        }
    }

    private static Issue invalidField(int rowNumber, String field, String message) {
        return new Issue(rowNumber, INVALID_FIELD, Collections.singletonList(field), message);
    }

    public static final class Validation {
        private final ImportRow normalizedRow;
        private final List<Issue> issues;

        private Validation(ImportRow normalizedRow, List<Issue> issues) {
            this.normalizedRow = normalizedRow;
            this.issues = Collections.unmodifiableList(issues);
        }

        public Optional<ImportRow> getValidRow() {
            return issues.isEmpty() ? Optional.of(normalizedRow) : Optional.empty();
        }

        // Implements: [AC-29]. An invalid supplied value remains a row error, not a missing field.
        List<String> missingAnalysisFields(Set<String> retained, Set<String> displayed) {
            return normalizedRow.missingAnalysisFields(retained, displayed);
        }

        public List<Issue> getIssues() {
            return issues;
        }
    }

    public static final class Issue {
        private final Integer rowNumber;
        private final String code;
        private final List<String> fields;
        private final String message;

        private Issue(Integer rowNumber, String code, List<String> fields, String message) {
            this.rowNumber = rowNumber;
            this.code = code;
            this.fields = Collections.unmodifiableList(fields);
            this.message = message;
        }

        public Integer getRowNumber() {
            return rowNumber;
        }

        public String getCode() {
            return code;
        }

        public List<String> getFields() {
            return fields;
        }

        public String getMessage() {
            return message;
        }
    }
}
