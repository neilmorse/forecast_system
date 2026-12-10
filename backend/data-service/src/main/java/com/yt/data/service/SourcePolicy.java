package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.ImportBatchMapper.Row;
import com.yt.data.mapper.ImportBatchMapper.FieldChange;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import com.yt.data.parse.ImportTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class SourcePolicy {
    private static final TypeReference<Map<String, String>> ROW_FIELDS = new TypeReference<Map<String, String>>() { };
    static final String FILE_CHANNEL = "文件导入（原始来源未提供）";
    private static final String DESCRIPTION_EXCERPT = "descriptionExcerpt";
    private static final String SOURCE_CHANNEL = "sourceChannel";
    private static final Pattern CONTACT_LINE = Pattern.compile("(?:^|\\R)\\h*联系：");
    private static final String SKILL_LINE_PREFIX = "技能：";
    private static final Set<String> FIELD_CODES = new HashSet<>(Arrays.asList(
            "companyName", "jobTitle", "publishedOn", "headcount", "region", "workCity", "industryCategory", "education", "experience",
            "salary", DESCRIPTION_EXCERPT, "skillRequirements", "toolRequirements", "engineeringCapabilities",
            SOURCE_CHANNEL, "obtainedAt", "sourcePublicationNumber", "originalUrl", "provenance", "confirmationBasis"));

    private static final Set<String> APPROVED_FILENAMES = new HashSet<>(Arrays.asList(
            "standard.csv", "standard.xlsx", "aliases.csv", "aliases.xlsx"));
    private static final Set<String> APPROVED_ALIASES = new HashSet<>(Arrays.asList(
            "公司名称", "招聘职位", "授权来源", "实际取得时间", "逐行出处", "发布日期", "地点", "所属行业", "月薪范围",
            "证券代码", "上市公司名称", "下属人数", "岗位编码"));

    // Implements: [INV-01] [AC-24] [AC-25]. Synthetic batch metadata is allowlisted independently of cell values.
    static String approvedBasename(String filename) {
        if (filename == null) {
            return null;
        }
        String basename = filename.substring(1 + Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\')));
        return APPROVED_FILENAMES.contains(basename) ? basename : null;
    }

    static String approvedSourceName(String name) {
        return ImportTemplate.isStandardHeader(name) || APPROVED_ALIASES.contains(name) ? name : null;
    }

    private final SourcePolicyMapper mapper;
    private final ObjectMapper json;

    public SourcePolicy(SourcePolicyMapper mapper, ObjectMapper json) {
        this.mapper = mapper;
        this.json = json;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25]
    public Map<String, String> retain(long scopeId, String sourceChannel, Map<String, String> fields,
                                      String jobDescription) {
        return retain(requireSourceUse(scopeId, sourceChannel), sourceChannel, fields, jobDescription);
    }

    Map<String, String> retain(SourceUse sourceUse, String sourceChannel, Map<String, String> fields,
                               String jobDescription) {
        if (!sourceUse.canAcquire()) {
            throw new AccessDeniedException("来源用途不允许访问");
        }
        Set<String> allowed = retainFields(sourceUse.getSourceId(), sourceUse.getRetainFields());
        Map<String, String> retained = project(fields, allowed);
        if (allowed.contains(SOURCE_CHANNEL)) {
            retained.put(SOURCE_CHANNEL, sourceChannel);
        }
        retained.remove(DESCRIPTION_EXCERPT);
        if (allowed.contains(DESCRIPTION_EXCERPT) && jobDescription != null) {
            String excerpt = FILE_CHANNEL.equals(sourceChannel) ? fileDescription(jobDescription) : approvedSkillExcerpt(jobDescription);
            if (!excerpt.isEmpty()) {
                retained.put(DESCRIPTION_EXCERPT, excerpt);
            }
        }
        return retained;
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25]
    public Map<String, String> display(long scopeId, String sourceChannel, Map<String, String> retainedFields) {
        SourceUse sourceUse = requireSourceUse(scopeId, sourceChannel);
        return project(retainedFields, displayFields(sourceUse.getSourceId(), sourceUse.getDisplayFields()));
    }

    SourceUse fileImportPolicy(long scope) {
        return mapper.findSourceUse(scope, FILE_CHANNEL).orElseGet(() -> {
            String fields = json.valueToTree(new java.util.TreeSet<>(FIELD_CODES)).toString();
            if (mapper.createFilePolicy(scope, FILE_CHANNEL, fields) != 1)
                throw new IllegalStateException("文件导入来源策略初始化失败");
            return requireSourceUse(scope, FILE_CHANNEL);
        });
    }

    SourceUse requireSourceUse(long scopeId, String sourceChannel) {
        return mapper.findSourceUse(scopeId, sourceChannel)
                .orElseThrow(() -> new AccessDeniedException("来源用途不允许访问"));
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25]
    void checkRetainedSource(long scopeId, long sourceId, Set<String> retainedFields) {
        SourceUse source = mapper.findSourceUseById(scopeId, sourceId)
                .orElseThrow(() -> new AccessDeniedException("来源用途不允许访问"));
        if (!source.canAcquire() || !allowedFields(source.getSourceId(), source.getRetainFields(), "retain_fields")
                .containsAll(retainedFields) || Collections.disjoint(retainedFields,
                displayFields(source.getSourceId(), source.getDisplayFields()))) {
            throw new AccessDeniedException("来源用途不允许访问");
        }
    }

    // Implements: [AC-24] [AC-25]. Replay and submission use the same current source checks.
    Map<String, String> checkRetainedRow(Row row) {
        Map<String, String> fields;
        try {
            fields = json.readValue(row.fields, ROW_FIELDS);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("导入行的受控字段无效，行号 " + row.rowNumber, failure);
        }
        if (row.sourceId != null) {
            Set<String> retained = new HashSet<>(fields.keySet());
            retained.add(SOURCE_CHANNEL);
            if (row.obtainedAt != null) retained.add("obtainedAt");
            if (row.sourcePublicationNumber != null) retained.add("sourcePublicationNumber");
            if (row.originalUrl != null) retained.add("originalUrl");
            if (row.provenance != null) retained.add("provenance");
            try {
                checkRetainedSource(row.scopeId, row.sourceId, retained);
            } catch (AccessDeniedException denied) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许访问", denied);
            }
        }
        return fields;
    }

    Set<String> retainFields(long sourceId, String configured) {
        return allowedFields(sourceId, configured, "retain_fields");
    }

    Set<String> displayFields(long sourceId, String configured) {
        return allowedFields(sourceId, configured, "display_fields");
    }

    void requireRetainField(DisplayPolicy policy, String field) {
        if (!allowsField(policy, field, true)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "来源用途不允许留存字段");
        }
    }

    // Implements: [AC-21] [AC-25] [INV-01]. The old and proposed value have independent evidence.
    boolean canDisplayChange(FieldChange change, Map<Long, DisplayPolicy> policies) {
        return allowsField(policies.get(change.sourceId), change.field, false)
                && (change.previousValue == null || allowsField(policies.get(change.previousSourceId), change.field, false));
    }

    // Implements: [INV-01] [AC-24] [AC-27]. Read existing samples using their own source and target field.
    boolean canDisplaySample(DisplayPolicy policy, String field) {
        return allowsField(policy, field, false) && allowsField(policy, field, true);
    }

    static boolean containsContactLine(String basis) {
        return basis != null && CONTACT_LINE.matcher(basis).find();
    }

    boolean canDisplayBasis(FieldChange change, Map<Long, DisplayPolicy> policies) {
        return allowsField(policies.get(change.sourceId), "confirmationBasis", false)
                && (change.previousValue == null || allowsField(policies.get(change.previousSourceId), "confirmationBasis", false));
    }

    boolean canConfirm(FieldChange change, Map<Long, DisplayPolicy> policies) {
        return canDisplayChange(change, policies) && canDisplayBasis(change, policies)
                && allowsField(policies.get(change.sourceId), "confirmationBasis", true)
                && (change.previousValue == null || allowsField(policies.get(change.previousSourceId), "confirmationBasis", true));
    }

    // Implements: [AC-21] [AC-25] [AC-30]. An analyst needs a visible original link or provenance.
    boolean canCheckEvidence(FieldChange change, Map<Long, DisplayPolicy> policies) {
        return hasVisibleEvidence(policies.get(change.sourceId), change.hasUrl, change.hasProvenance)
                && (change.previousValue == null || hasVisibleEvidence(policies.get(change.previousSourceId),
                change.previousHasUrl, change.previousHasProvenance));
    }

    private boolean hasVisibleEvidence(DisplayPolicy policy, boolean hasUrl, boolean hasProvenance) {
        return (hasUrl && allowsField(policy, "originalUrl", false))
                || (hasProvenance && allowsField(policy, "provenance", false));
    }

    private boolean allowsField(DisplayPolicy policy, String field, boolean retention) {
        if (policy == null) {
            return false;
        }
        return retention ? allowedFields(policy.sourceId, policy.retainFields, "retain_fields").contains(field)
                : displayFields(policy.sourceId, policy.displayFields).contains(field);
    }

    private Set<String> allowedFields(long sourceId, String fieldCodes, String column) {
        String message = "来源用途字段白名单无效，来源 ID " + sourceId + "，字段 " + column;
        JsonNode values;
        try {
            values = json.readTree(fieldCodes);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException(message, failure);
        }
        if (!values.isArray()) {
            throw new IllegalStateException(message);
        }

        Set<String> allowed = new HashSet<>();
        for (JsonNode value : values) {
            if (!value.isTextual() || !FIELD_CODES.contains(value.textValue()) || !allowed.add(value.textValue())) {
                throw new IllegalStateException(message);
            }
        }
        return allowed;
    }

    static Map<String, String> project(Map<String, String> fields, Set<String> allowed) {
        Map<String, String> projection = new LinkedHashMap<>();
        fields.forEach((field, value) -> {
            if (allowed.contains(field) && value != null) {
                projection.put(field, value);
            }
        });
        return projection;
    }

    // Implements: [INV-01] [AC-24]. The synthetic format places contact information on a separate labeled line.
    private static final java.util.regex.Pattern CONTACT_DETAILS = java.util.regex.Pattern.compile(
            "(?i)[\\w.+%-]+@[\\w.-]+\\.[a-z]{2,}|(?<!\\d)(?:\\+?86[- ]?)?1[3-9]\\d{9}(?!\\d)|(?<!\\d)0\\d{2,3}[- ]?\\d{7,8}(?!\\d)");
    private static final Pattern WORK_ADDRESS = Pattern.compile("(?:上班|工作|办公)地址\\h*[:：]");
    private static final Pattern BUSINESS_WECHAT = Pattern.compile(
            "(?:^|负责|开展|熟悉|掌握|包括|[、及和])微信(?:平台营销|营销策划|公众号运营|小程序开发)(?!\\h*(?:[:：]|账号|二维码))"
                    + "|[、，]微信(?=(?:[、，][\\p{IsHan}]{1,8})?等新媒体)");
    private static final Pattern FILE_CONTACT = Pattern.compile("联系人|联系电话|联系方式|联系[：:]|微信|邮箱|投递地址");

    public static String fileDescription(String description) {
        if (com.yt.data.parse.ImportRow.isBlank(description)) return "";
        return Arrays.stream(description.split("\\R"))
                // Mask recognised business phrases only for detection; retain the original wording as evidence.
                .filter(line -> !FILE_CONTACT.matcher(BUSINESS_WECHAT.matcher(line).replaceAll(" ")).find())
                .map(line -> WORK_ADDRESS.split(line, 2)[0])
                .map(line -> CONTACT_DETAILS.matcher(line).replaceAll(" ").trim())
                .filter(line -> !line.isEmpty()).collect(Collectors.joining("\n"));
    }

    private static String approvedSkillExcerpt(String jobDescription) {
        return Arrays.stream(jobDescription.split("\\R"))
                .filter(line -> line.startsWith(SKILL_LINE_PREFIX))
                .map(line -> line.substring(SKILL_LINE_PREFIX.length()).trim())
                .filter(skill -> !skill.isEmpty())
                .collect(Collectors.joining("\n"));
    }
}
