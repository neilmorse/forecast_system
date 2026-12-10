package com.yt.data.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import com.yt.data.service.IndustryAnalysisService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CourseCatalogControllerTest {
    @Test @DisplayName("AC-41 仅同步已确认且可用于教学的产业标签，撤权后隐藏旧快照中的标签")
    void filtersSnapshotOnReadAndDerivesSyncInputOnServer() {
        Jwt jwt=mock(Jwt.class);
        when(jwt.getSubject()).thenReturn("11");
        BusinessServiceClient client=mock(BusinessServiceClient.class);
        IndustryAnalysisService analysis=mock(IndustryAnalysisService.class);
        IndustryAnalysisService.Result permitted=new IndustryAnalysisService.Result();
        permitted.skills.put("需求分析",3L);
        when(analysis.query(jwt,101,null,null,null,1,1,true)).thenReturn(permitted);
        ObjectMapper json=new ObjectMapper();
        CourseCatalogController catalog=new CourseCatalogController(mock(AuthorizationClient.class),client,analysis,json);
        String path="/internal/scopes/101/course-systems/2/tags?actor=11";
        when(client.exchange("curriculum-service",path,HttpMethod.GET,null)).thenReturn(json.createArrayNode().add("需求分析").add("旧标签"));
        assertThat(catalog.tags(101,2,jwt)).isEqualTo(json.createArrayNode().add("需求分析"));
        ObjectNode request=json.createObjectNode().put("version","3");
        request.putArray("tags").add("未获准");
        catalog.sync(101,2,jwt,request);
        ArgumentCaptor<ObjectNode> body=ArgumentCaptor.forClass(ObjectNode.class);
        verify(client).exchange(eq("curriculum-service"),eq(path),eq(HttpMethod.POST),body.capture());
        assertThat(body.getValue().get("tags")).isEqualTo(json.createArrayNode().add("需求分析"));
        assertThat(body.getValue().get("version").asText()).isEqualTo("3");
    }
}
