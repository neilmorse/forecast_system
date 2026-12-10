package com.yt.data.service;

import com.yt.data.parse.ImportTemplate;
import com.yt.data.parse.ImportTemplate.ColumnMapping;
import com.yt.data.parse.ImportTemplateException;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Implements: [REQ-02] [AC-27] [AC-28]
public final class ColumnSelection {
    public final int sourceIndex;
    public final String targetField;
    public final String identityBasis;

    public ColumnSelection(int sourceIndex, String targetField, String identityBasis) {
        this.sourceIndex = sourceIndex;
        this.targetField = targetField;
        this.identityBasis = identityBasis;
    }

    // Validate the complete choice before returning fields for saving or reading rows.
    public static Map<Integer, String> selectedFields(List<String> headers, List<ColumnSelection> choices) {
        Map<Integer, String> fields = new LinkedHashMap<>();
        for (ColumnMapping column : selectedColumns(headers, choices)) {
            fields.put(column.sourceIndex, column.targetField);
        }
        return fields;
    }

    // Keep an explicitly identified source governed by its own policy even if skipped in the UI.
    public static Map<Integer,String> importFields(List<String> headers, List<ColumnSelection> choices) {
        Map<Integer,String> fields = selectedFields(headers, choices);
        for (int i = 0; i < headers.size(); i++) {
            if (!java.util.Arrays.asList("来源渠道", "授权来源", "数据来源", "来源").contains(headers.get(i))) continue;
            if ("sourceChannel".equals(fields.get(i + 1))) continue;
            if (fields.get(i + 1) != null || fields.containsValue("sourceChannel"))
                throw new ImportTemplateException(1, "请核对原文件的来源渠道映射");
            fields.put(i + 1, "sourceChannel");
        }
        return fields;
    }

    static List<ColumnMapping> selectedColumns(List<String> headers, List<ColumnSelection> choices) {
        List<ColumnMapping> columns = ImportTemplate.prefill(headers);
        Map<Integer, ColumnSelection> byIndex = new HashMap<>();
        Set<String> targets = new HashSet<>();
        Set<String> duplicates = new HashSet<>();
        for (ColumnSelection choice : choices) {
            if (choice.sourceIndex < 1 || choice.sourceIndex > columns.size()) {
                throw new ImportTemplateException(1, "第 " + choice.sourceIndex + " 列不属于文件表头");
            }
            if (byIndex.put(choice.sourceIndex, choice) != null) {
                throw new ImportTemplateException(1, "第 " + choice.sourceIndex + " 列有多项选择");
            }
            ColumnMapping selected = columns.get(choice.sourceIndex - 1).select(choice.targetField);
            columns.set(choice.sourceIndex - 1, selected);
            String target = selected.targetField;
            if (target != null && !targets.add(target)) {
                duplicates.add(target);
            }
        }
        if (!duplicates.isEmpty()) {
            List<Issue> issues = new ArrayList<>();
            for (ColumnSelection choice : choices) {
                if (duplicates.contains(choice.targetField)) {
                    issues.add(new Issue(choice.sourceIndex, choice.targetField));
                }
            }
            throw new DuplicateTargetMapping(issues);
        }

        for (ColumnMapping column : columns) {
            ColumnSelection choice = byIndex.get(column.sourceIndex);
            String field = choice == null ? null : choice.targetField;
            if ("sourcePublicationNumber".equals(field) && "岗位编码".equals(StringUtils.trimWhitespace(column.sourceName))
                    && !StringUtils.hasText(choice.identityBasis)) {
                throw new ImportTemplateException(1, "第 " + column.sourceIndex + " 列的岗位编码缺少单次招聘发布识别依据");
            }
            if (choice == null) {
                columns.set(column.sourceIndex - 1, column.select(null));
            }
        }
        return columns;
    }

    public static final class Issue {
        public final int sourceIndex;
        public final String field;

        private Issue(int sourceIndex, String field) {
            this.sourceIndex = sourceIndex;
            this.field = field;
        }
    }

    public static final class DuplicateTargetMapping extends RuntimeException {
        public final String code = "DUPLICATE_TARGET_MAPPING";
        public final List<Issue> issues;

        private DuplicateTargetMapping(List<Issue> issues) {
            super("多个源列选择了同一目标字段");
            this.issues = Collections.unmodifiableList(issues);
        }
    }
}
