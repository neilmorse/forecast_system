package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ModelHistoryTest {
    @Test @DisplayName("AC-35 岗位历史按范围、操作人、发布编号和游标查询")
    void publicationHistory() {
        ObjectMapper json=new ObjectMapper();
        BusinessServiceClient client=mock(BusinessServiceClient.class);
        AuthorizationClient auth=mock(AuthorizationClient.class);
        Jwt actor=mock(Jwt.class);
        when(actor.getSubject()).thenReturn("11");
        String path="/internal/scopes/101/analysis-tasks?actor=11&beforeId=25&publicationId=3";
        when(client.exchange("ai-service",path,HttpMethod.GET,null)).thenReturn(json.createArrayNode());
        ModelAnalysisService service=new ModelAnalysisService(auth,client,
                mock(PublicationQueryService.class),json,null);
        assertThat(service.history(actor,101,3L,25).size()).isZero();
        verify(auth).check(actor,"101",AuthorizationClient.Action.QUERY_RESULT);
        verify(client).exchange("ai-service",path,HttpMethod.GET,null);
    }
}
