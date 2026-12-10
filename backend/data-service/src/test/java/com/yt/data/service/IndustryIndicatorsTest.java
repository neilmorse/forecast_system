package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.PublicationMapper.*;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.security.AuthorizationClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

class IndustryIndicatorsTest {
    @Test @DisplayName("AC-34 只统计实际导入的可见发布与字段，混合来源的样例人数不计入")
    void excludesAcceptanceEvidenceBeforeAggregating() {
        PublicationMapper data = mock(PublicationMapper.class);
        SourcePolicyMapper policies = mock(SourcePolicyMapper.class);
        SourcePolicyMapper.DisplayPolicy policy = new SourcePolicyMapper.DisplayPolicy();
        policy.sourceId = 1;
        policy.displayFields = "[\"jobTitle\",\"headcount\",\"sourceChannel\"]";
        when(policies.findDisplayPolicies(101)).thenReturn(Collections.singletonList(policy));
        PublicationQueryService projection = new PublicationQueryService(null, data, policies, new SourcePolicy(policies, new ObjectMapper()));
        IndustryAnalysisService analysis = new IndustryAnalysisService(mock(AuthorizationClient.class), data, projection, policies);
        List<Long> ids = Arrays.asList(1L, 2L, 3L);
        List<Publication> records = new ArrayList<>();
        List<Evidence> evidence = new ArrayList<>();
        for (long id : ids) {
            Publication row = new Publication();
            row.id = id;
            row.headcount = id == 3 ? "7" : "900719925474099312345";
            records.add(row);
            Evidence original = new Evidence();
            original.id = id; original.publicationId = id; original.sourceId = 1;
            evidence.add(original);
        }
        Evidence actual = new Evidence();
        actual.id = 4; actual.publicationId = 2; actual.sourceId = 1;
        evidence.add(actual);
        policy.sourceChannel = "同一来源";
        when(data.findAcceptanceEvidenceIds(101, ids)).thenReturn(new HashSet<>(Arrays.asList(1L, 2L)));
        when(data.countVisible(101)).thenReturn(3L);
        when(data.findVisibleIds(101,0,100)).thenReturn(ids);
        when(data.findPagePublications(101,ids)).thenReturn(records);
        when(data.findPageEvidence(101,ids)).thenReturn(evidence);
        IndustryAnalysisService.Result result = analysis.query(null,101,null,null,null,1,20,false);
        assertThat(result.items).extracting(item -> item.id).containsExactly("2", "3");
        assertThat(result.publicationCount).isEqualTo(2);
        assertThat(result.missingHeadcountCount).isEqualTo(1);
        assertThat(result.getKnownHeadcount()).isEqualTo("7");
    }

    @Test @DisplayName("AC-12/AC-34 跨页同名发布独立计数，仅可见并已核实的岗位进入协同比例分母")
    void projectedIndicators() {
        PublicationMapper data=mock(PublicationMapper.class);
        SourcePolicyMapper policies=mock(SourcePolicyMapper.class);
        SourcePolicyMapper.DisplayPolicy policy=new SourcePolicyMapper.DisplayPolicy();
        policy.sourceId=1; policy.displayFields="[\"companyName\",\"jobTitle\",\"workCity\",\"industryCategory\",\"skillRequirements\"]";
        when(policies.findDisplayPolicies(101)).thenReturn(Collections.singletonList(policy));
        when(policies.teachingPolicies(101)).thenReturn(Collections.singletonList(policy));
        PublicationQueryService projection=new PublicationQueryService(null,data,policies,new SourcePolicy(policies,new ObjectMapper()));
        IndustryAnalysisService service=new IndustryAnalysisService(mock(AuthorizationClient.class),data,projection,policies);
        List<Long> ids=Arrays.asList(1L,2L,3L);
        List<Publication> rows=new ArrayList<>();
        List<Evidence> evidence=new ArrayList<>();
        for(long id:ids) {
            Publication p=new Publication(); p.id=id; p.companyName="同名企业"; p.jobTitle="测试"; p.workCity="上海"; p.skillRequirements="使用 Java 和 JAVA 开发，了解 JavaScript";
            p.industryCategory=id==2 ? "软件" : "制造";
            rows.add(p);
            Evidence e=new Evidence();e.publicationId=id;e.sourceId=1;e.id=id;e.obtainedAt=LocalDateTime.of(2026,1,1,0,0);
            evidence.add(e);
        }
        Classification yes=new Classification();yes.publicationId=1;yes.kind="AI_REQUIRED";yes.label="skillRequirements";
        Classification no=new Classification();no.publicationId=3;no.kind="AI_ABSENT";no.label="skillRequirements";
        when(data.countVisible(101)).thenReturn(3L);
        when(data.findVisibleIds(101,0,100)).thenReturn(ids);
        when(data.findPagePublications(101,ids)).thenReturn(rows);
        when(data.findPageEvidence(101,ids)).thenReturn(evidence);
        when(data.classifications(101,ids)).thenReturn(Arrays.asList(yes,no));
        Map<String,String> term = new HashMap<>();
        term.put("label","Java"); term.put("term","Java");
        Map<String,String> partial = new HashMap<>();
        partial.put("label","Script"); partial.put("term","Script");
        when(data.dictionaryTerms(101)).thenReturn(Arrays.asList(term,partial));
        IndustryAnalysisService.Result result=service.query(null,101,null,null,null,2,1,false);
        assertThat(result.publicationCount).isEqualTo(3);
        assertThat(result.workCities).containsEntry("上海",3L);
        assertThat(result.skillMentions).containsOnly(org.assertj.core.api.Assertions.entry("Java",3L));
        assertThat(result.skills).isEmpty();
        assertThat(result.items.get(0).possibleDuplicate).isTrue();
        assertThat(result.collaborationReviewed).isEqualTo(2);
        assertThat(result.collaborationRequired).isEqualTo(1);
        // AC-34 行业与城市组合筛选，选项覆盖分页外及不匹配的可见发布。
        result=service.query(null,101,null,null,"未经审核",1,1,false,"上海","软件");
        assertThat(result.items).extracting(item -> item.id).containsExactly("2");
        assertThat(result.publicationCount).isEqualTo(1);
        assertThat(result.filterOptions.industries).containsExactlyInAnyOrder("软件","制造");
        assertThat(result.filterOptions.jobFamilies).containsExactly("未经审核");
        policy.displayFields="[\"jobTitle\"]";
        result=service.query(null,101,null,null,null,1,1,true);
        assertThat(result.items.get(0).possibleDuplicate).isFalse();
        assertThat(result.collaborationReviewed).isZero();
        assertThat(result.workCities).isEmpty();
        assertThat(result.filterOptions.industries).isEmpty();
        assertThat(result.filterOptions.cities).isEmpty();
        assertThat(result.skillMentions).isEmpty();
    }
}
