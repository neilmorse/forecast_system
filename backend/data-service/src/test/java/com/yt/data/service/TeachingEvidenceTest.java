package com.yt.data.service;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
class TeachingEvidenceTest {
    @Test @DisplayName("AC-07 只有汇总和岗位名称时提示语境不足，获准的非空技能原文可供核验")
    void contextRequiresText() {
        Map<String,String> fields=new HashMap<>(); fields.put("jobTitle","测试");fields.put("headcount","3");
        assertThat(TeachingEvidence.hasContext(fields)).isFalse();
        fields.put("descriptionExcerpt"," ");assertThat(TeachingEvidence.hasContext(fields)).isFalse();
        fields.put("skillRequirements","用 Git 解决冲突");assertThat(TeachingEvidence.hasContext(fields)).isTrue();
    }
}
