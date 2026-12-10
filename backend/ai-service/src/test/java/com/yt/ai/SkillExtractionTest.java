package com.yt.ai;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import static org.assertj.core.api.Assertions.*;
class SkillExtractionTest {
    private final ObjectMapper json=new ObjectMapper();
    @Test @DisplayName("AC-05/AC-11 抽取完成无结果独立于无效响应，候选须有获准字段的连续原文")
    void extractionContract() throws Exception {
        JsonNode fields=json.createObjectNode().put("skillRequirements","使用 Git 完成协作");
        assertThat(SkillExtraction.parse(json,"{\"candidates\":[]}",fields).size()).isZero();
        assertThatThrownBy(()->SkillExtraction.parse(json,"",fields)).isInstanceOf(IllegalStateException.class);
        String candidate="{\"candidates\":[{\"field\":\"skillRequirements\",\"term\":\"Git\",\"quote\":\"使用 Git\",\"certain\":true}]}";
        assertThat(SkillExtraction.parse(json,candidate,fields).get(0).get("term").asText()).isEqualTo("Git");
        assertThatThrownBy(()->SkillExtraction.parse(json,candidate.replace("使用 Git","掌握 Git"),fields)).isInstanceOf(IllegalStateException.class);
    }
}
