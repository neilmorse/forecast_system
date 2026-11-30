package com.yt.data.parse;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Implements: [REQ-02] [AC-02] [AC-18]
final class ImportTemplate {
    static final String PUBLISHED_ON = "publishedOn";
    private static final Map<String, String> HEADER_FIELDS = new LinkedHashMap<>();

    static {
        HEADER_FIELDS.put("企业名称", "companyName");
        HEADER_FIELDS.put("岗位名称", "jobTitle");
        HEADER_FIELDS.put("来源渠道", "sourceChannel");
        HEADER_FIELDS.put("取得时间", "obtainedAt");
        HEADER_FIELDS.put("原始链接", "originalUrl");
        HEADER_FIELDS.put("出处", "provenance");
        HEADER_FIELDS.put("发布编号", "sourcePublicationNumber");
        HEADER_FIELDS.put("原始发布日期", PUBLISHED_ON);
        HEADER_FIELDS.put("地区", "region");
        HEADER_FIELDS.put("学历", "education");
        HEADER_FIELDS.put("经验", "experience");
        HEADER_FIELDS.put("薪资", "salary");
        HEADER_FIELDS.put("岗位描述", "jobDescription");
        HEADER_FIELDS.put("招聘人数", "headcount");
        HEADER_FIELDS.put("技能要求", "skillRequirements");
        HEADER_FIELDS.put("工具要求", "toolRequirements");
        HEADER_FIELDS.put("工程能力", "engineeringCapabilities");
    }

    private ImportTemplate() {
    }

    static Map<Integer, String> fieldsByColumn(List<String> headers) {
        Set<String> missing = new LinkedHashSet<>(HEADER_FIELDS.keySet());
        Map<Integer, String> fields = new LinkedHashMap<>();
        for (int column = 0; column < headers.size(); column++) {
            String header = headers.get(column);
            if (header == null || header.trim().isEmpty()) {
                continue;
            }
            String field = HEADER_FIELDS.get(header);
            if (field == null) {
                throw new ImportTemplateException(1, "表头第 " + (column + 1) + " 列为未知模板字段");
            }
            if (!missing.remove(header)) {
                throw new ImportTemplateException(1, "表头字段重复 " + header);
            }
            fields.put(column, field);
        }
        if (!missing.isEmpty()) {
            throw new ImportTemplateException(1, "缺少表头字段 " + String.join("、", missing));
        }
        return fields;
    }
}
