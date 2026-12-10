package com.yt.data.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.security.BusinessServiceClient;
import com.yt.data.service.ImportPreviewService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportSkillTagControllerTest {
    private final ImportPreviewService previews = mock(ImportPreviewService.class);
    private final BusinessServiceClient ai = mock(BusinessServiceClient.class);
    private final ObjectMapper json = new ObjectMapper();
    private final ImportSkillTagController controller = new ImportSkillTagController(previews, ai, json);
    private final Jwt jwt = Jwt.withTokenValue("test").header("alg", "RS256").subject("10101").build();
    private final MockMultipartFile file = new MockMultipartFile("file","standard.csv","text/csv",new byte[]{1});

    @Test @DisplayName("AC-40 尚无获准技能文本时跳过模型，模型返回前失权时丢弃标签")
    void skipsEmptyTextAndRechecksGrantsAfterProvider() throws Exception {
        List<String> empty = Collections.emptyList();
        when(previews.tagTexts(eq(jwt),eq(101L),eq(42L),eq(1L),anyString(),any()))
                .thenReturn(empty).thenReturn(Collections.singletonList("K8s")).thenReturn(empty);
        assertFalse(controller.match(jwt,101,42,1,0,null,file).getBody().get("hasEvidence").asBoolean());
        verifyNoInteractions(ai);
        when(ai.exchange(anyString(),anyString(),any(),any())).thenReturn(json.createArrayNode());
        assertThrows(ResponseStatusException.class, () -> controller.match(jwt,101,42,1,0,null,file));
    }

    @Test @DisplayName("AC-40 全批技能文本分组匹配，仅相同授权快照可继续")
    void matchesAllAuthorizedPages() throws Exception {
        List<String> texts = Arrays.asList("a","b","c","d","e","f","g","h","i","j","k","l","m");
        when(previews.tagTexts(eq(jwt),eq(101L),eq(42L),eq(1L),anyString(),any())).thenReturn(texts);
        when(ai.exchange(anyString(),anyString(),any(),any())).thenReturn(json.createArrayNode());
        com.fasterxml.jackson.databind.node.ObjectNode first = controller.match(jwt,101,42,1,0,null,file).getBody();
        assertEquals(12, first.get("next").intValue());
        assertThrows(ResponseStatusException.class, () -> controller.match(jwt,101,42,1,12,"old",file));
        assertTrue(controller.match(jwt,101,42,1,12,first.get("snapshot").asText(),file).getBody().get("next").isNull());
        verify(ai).exchange(anyString(),anyString(),any(),eq(Collections.singletonList("m")));
    }
}
