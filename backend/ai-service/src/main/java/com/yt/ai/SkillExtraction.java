package com.yt.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.util.Arrays;
import java.util.List;

final class SkillExtraction {
    static final List<String> TEXT_FIELDS=Arrays.asList("skillRequirements","descriptionExcerpt","jobTitle","toolRequirements","engineeringCapabilities");
    static ArrayNode parse(ObjectMapper json,String content,JsonNode fields) {
        if (content==null || content.trim().isEmpty()) throw invalid();
        JsonNode root;
        try { root=json.readTree(content); } catch(JsonProcessingException e) { throw invalid(); }
        JsonNode candidates=root.path("candidates");
        if (!candidates.isArray() || candidates.size()>64) throw invalid();
        ArrayNode checked=json.createArrayNode();
        for(JsonNode candidate:candidates) {
            String field=candidate.path("field").asText(""),term=candidate.path("term").asText("").trim();
            String quote=candidate.path("quote").asText("");
            if (!TEXT_FIELDS.contains(field) || term.isEmpty() || term.length()>191 || quote.length()>1000
                    || !quote.contains(term) || !fields.path(field).asText("").contains(quote) || !candidate.path("certain").isBoolean())
                throw invalid();
            checked.addObject().put("field",field).put("term",term).put("quote",quote).put("certain",candidate.get("certain").booleanValue());
        }
        return checked;
    }
    private static IllegalStateException invalid() {return new IllegalStateException("模型未返回可核对原文的抽取结果");}
}
