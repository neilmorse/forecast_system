package com.yt.data.parse;

import com.yt.data.service.ColumnSelection;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// Implements: [REQ-02] [AC-02] [AC-18]
public final class ImportTemplate {
    static final String PUBLISHED_ON = "publishedOn";
    private static final Map<String, String> STANDARD_TARGETS = new LinkedHashMap<>();

    private static final Set<String> LEGACY_HEADERS;

    static {
        STANDARD_TARGETS.put("企业名称", "companyName");
        STANDARD_TARGETS.put("岗位名称", "jobTitle");
        STANDARD_TARGETS.put("来源渠道", "sourceChannel");
        STANDARD_TARGETS.put("取得时间", "obtainedAt");
        STANDARD_TARGETS.put("原始链接", "originalUrl");
        STANDARD_TARGETS.put("出处", "provenance");
        STANDARD_TARGETS.put("发布编号", "sourcePublicationNumber");
        STANDARD_TARGETS.put("原始发布日期", PUBLISHED_ON);
        STANDARD_TARGETS.put("地区", "region");
        STANDARD_TARGETS.put("工作城市", "workCity");
        STANDARD_TARGETS.put("行业分类", "industryCategory");
        STANDARD_TARGETS.put("学历", "education");
        STANDARD_TARGETS.put("经验", "experience");
        STANDARD_TARGETS.put("薪资", "salary");
        STANDARD_TARGETS.put("岗位描述", "descriptionExcerpt");
        STANDARD_TARGETS.put("招聘人数", "headcount");
        STANDARD_TARGETS.put("技能要求", "skillRequirements");
        STANDARD_TARGETS.put("工具要求", "toolRequirements");
        STANDARD_TARGETS.put("工程能力", "engineeringCapabilities");

        LEGACY_HEADERS = new LinkedHashSet<>(STANDARD_TARGETS.keySet());
        LEGACY_HEADERS.remove("工作城市");
        LEGACY_HEADERS.remove("行业分类");
    }

    private ImportTemplate() {
    }

    // Implements: [REQ-02] [AC-02] [AC-27]
    public static byte[] xlsxTemplate() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            Row header = workbook.createSheet("招聘发布").createRow(0);
            int column = 0;
            for (String name : STANDARD_TARGETS.keySet()) {
                header.createCell(column++).setCellValue(name);
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    // Implements: [REQ-02] [AC-02] [AC-27]
    public static byte[] csvTemplate() throws IOException {
        StringBuilder output = new StringBuilder();
        try (CSVPrinter csv = new CSVPrinter(output, CSVFormat.RFC4180)) {
            csv.printRecord(STANDARD_TARGETS.keySet());
        }
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    public static boolean isStandardHeader(String name) {
        return STANDARD_TARGETS.containsKey(name);
    }

    public enum MatchMethod { SAME_NAME, MANUAL, UNMATCHED }

    // Implements: [REQ-02] [AC-27]. The file position and source name survive a target change.
    public static final class ColumnMapping {
        public final int sourceIndex;
        public final String sourceName;
        public final String targetField;
        public final MatchMethod matchMethod;

        private ColumnMapping(int sourceIndex, String sourceName, String targetField) {
            this.sourceIndex = sourceIndex;
            this.sourceName = sourceName;
            this.targetField = targetField;
            if (targetField == null) {
                this.matchMethod = MatchMethod.UNMATCHED;
            } else {
                this.matchMethod = targetField.equals(STANDARD_TARGETS.get(sourceName)) ? MatchMethod.SAME_NAME : MatchMethod.MANUAL;
            }
        }

        public ColumnMapping select(String target) {
            if (Objects.equals(target, targetField)) {
                return this;
            }
            if (target != null && !STANDARD_TARGETS.containsValue(target)) {
                throw new ImportTemplateException(1, "第 " + sourceIndex + " 列的目标字段无效：" + target);
            }
            return new ColumnMapping(sourceIndex, sourceName, target);
        }
    }

    public static String prefilledTarget(String header) {
        if (header == null) return null;
        String name = StringUtils.trimWhitespace(header);
        if ("岗位职责".equals(name) || "职位描述".equals(name)) return "descriptionExcerpt";
        if ("任职要求".equals(name)) return "skillRequirements";
        return STANDARD_TARGETS.get(name);
    }

    public static List<ColumnMapping> prefill(List<String> headers) {
        List<ColumnMapping> columns = new ArrayList<>(headers.size());
        for (String name : headers) {
            String target = prefilledTarget(name);
            columns.add(new ColumnMapping(columns.size() + 1, name, target));
        }
        return columns;
    }

    // Every source position is present, including columns the analyst skipped.
    public static Map<Integer, String> selectedFields(List<String> headers, Map<Integer, String> selection) {
        List<ColumnSelection> choices = new ArrayList<>(selection.size());
        for (Map.Entry<Integer, String> entry : selection.entrySet()) {
            if (entry.getKey() == null) {
                throw new ImportTemplateException(1, "源列位置不能为空");
            }
            choices.add(new ColumnSelection(entry.getKey(), entry.getValue(), null));
        }
        return ColumnSelection.selectedFields(headers, choices);
    }

    // The upload-before-mapping contract requires the original template and sends raw descriptions to SourcePolicy.
    static Map<Integer, String> fieldsByColumn(List<String> headers) {
        Set<String> missing = new LinkedHashSet<>(LEGACY_HEADERS);
        Map<Integer, String> fields = new LinkedHashMap<>();
        for (ColumnMapping column : prefill(headers)) {
            String name = column.sourceName;
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            if (!LEGACY_HEADERS.contains(name)) {
                throw new ImportTemplateException(1, "表头第 " + column.sourceIndex + " 列为未知模板字段");
            }
            if (!missing.remove(name)) {
                throw new ImportTemplateException(1, "表头字段重复 " + name);
            }
            fields.put(column.sourceIndex, "descriptionExcerpt".equals(column.targetField) ? "jobDescription" : column.targetField);
        }
        if (!missing.isEmpty()) {
            throw new ImportTemplateException(1, "缺少表头字段 " + String.join("、", missing));
        }
        return fields;
    }
}
