package com.yt.data.service;

import com.yt.data.parse.ImportRow;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public final class ImportRowValidator {
    private static final String INVALID_FIELD = "INVALID_FIELD";
    private static final String MISSING_PROVENANCE = "MISSING_PROVENANCE";
    private static final String OBTAINED_AT = "obtainedAt";
    private static final String PUBLISHED_ON = "publishedOn";
    private static final String HEADCOUNT = "headcount";
    private static final String ORIGINAL_URL = "originalUrl";
    private static final String PROVENANCE = "provenance";
    private static final Pattern POSITIVE_HEADCOUNT = Pattern.compile("0*([1-9][0-9]*)");

    // Implements: [REQ-02] [AC-02] [AC-18]
    public Validation validate(ImportRow row) {
        int rowNumber = row.getRowNumber();
        Map<String, String> fields = new LinkedHashMap<>();
        row.getFields().forEach((field, value) -> {
            if (value != null && !value.trim().isEmpty()) {
                fields.put(field, value);
            }
        });

        List<Issue> issues = new ArrayList<>();
        requireField(issues, rowNumber, fields, "companyName", "企业名称");
        requireField(issues, rowNumber, fields, "jobTitle", "岗位名称");
        requireField(issues, rowNumber, fields, "sourceChannel", "来源渠道");
        requireField(issues, rowNumber, fields, OBTAINED_AT, "取得时间");
        if (!fields.containsKey(ORIGINAL_URL) && !fields.containsKey(PROVENANCE)) {
            issues.add(new Issue(rowNumber, MISSING_PROVENANCE, Arrays.asList(ORIGINAL_URL, PROVENANCE),
                    "至少填写原始链接或出处之一"));
        }
        validateHeadcount(issues, rowNumber, fields);
        validateDates(issues, rowNumber, fields);

        Optional<ImportRow> validRow = issues.isEmpty()
                ? Optional.of(new ImportRow(rowNumber, fields))
                : Optional.empty();
        return new Validation(validRow, issues);
    }

    private static void requireField(List<Issue> issues, int rowNumber, Map<String, String> fields, String field,
                                     String label) {
        if (!fields.containsKey(field)) {
            issues.add(invalidField(rowNumber, field, label + "必填"));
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
        private final Optional<ImportRow> validRow;
        private final List<Issue> issues;

        private Validation(Optional<ImportRow> validRow, List<Issue> issues) {
            this.validRow = validRow;
            this.issues = Collections.unmodifiableList(issues);
        }

        public Optional<ImportRow> getValidRow() {
            return validRow;
        }

        public List<Issue> getIssues() {
            return issues;
        }
    }

    public static final class Issue {
        private final int rowNumber;
        private final String code;
        private final List<String> fields;
        private final String message;

        private Issue(int rowNumber, String code, List<String> fields, String message) {
            this.rowNumber = rowNumber;
            this.code = code;
            this.fields = Collections.unmodifiableList(fields);
            this.message = message;
        }

        public int getRowNumber() {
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
