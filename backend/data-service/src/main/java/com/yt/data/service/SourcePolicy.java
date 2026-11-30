package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class SourcePolicy {
    private static final String DESCRIPTION_EXCERPT = "descriptionExcerpt";
    private static final String SOURCE_CHANNEL = "sourceChannel";
    private static final String SKILL_LINE_PREFIX = "技能：";
    private static final Set<String> FIELD_CODES = new HashSet<>(Arrays.asList(
            "companyName", "jobTitle", "publishedOn", "headcount", "region", "education", "experience",
            "salary", DESCRIPTION_EXCERPT, "skillRequirements", "toolRequirements", "engineeringCapabilities",
            SOURCE_CHANNEL, "obtainedAt", "sourcePublicationNumber", "originalUrl", "provenance", "confirmationBasis"));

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
        Set<String> allowed = allowedFields(sourceUse.getSourceId(), sourceUse.getRetainFields(), "retain_fields");
        Map<String, String> retained = project(fields, allowed);
        if (allowed.contains(SOURCE_CHANNEL)) {
            retained.put(SOURCE_CHANNEL, sourceChannel);
        }
        retained.remove(DESCRIPTION_EXCERPT);
        if (allowed.contains(DESCRIPTION_EXCERPT) && jobDescription != null) {
            String excerpt = approvedSkillExcerpt(jobDescription);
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

    Set<String> displayFields(long sourceId, String configured) {
        return allowedFields(sourceId, configured, "display_fields");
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
    private static String approvedSkillExcerpt(String jobDescription) {
        return Arrays.stream(jobDescription.split("\\R"))
                .filter(line -> line.startsWith(SKILL_LINE_PREFIX))
                .map(line -> line.substring(SKILL_LINE_PREFIX.length()).trim())
                .filter(skill -> !skill.isEmpty())
                .collect(Collectors.joining("\n"));
    }
}
