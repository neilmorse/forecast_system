package com.yt.data.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.DataServiceSecurity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.yt.data.security.AuthorizationClient.Action.DOWNLOAD_TEMPLATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(useDefaultFilters = false, includeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
        pattern = "com\\.yt\\.data\\.controller\\.ImportTemplateController"))
@Import({DataServiceSecurity.class, ApiExceptionHandler.class, ImportDtoMapperImpl.class})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class ImportTemplateControllerTest {
    private static final String PATH = "/api/scopes/{scopeId}/import-template";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockBean AuthorizationClient authorization;
    @MockBean JwtDecoder decoder;

    // Implements: [REQ-02] [AC-02] [AC-27]
    @ParameterizedTest(name = "AC-02/27 下载 format={0} 的模板，按源列位置读回标准目标字段表头")
    @NullSource
    @ValueSource(strings = {"xlsx", "csv"})
    void downloadsTheStandardHeadersAsXlsxByDefaultOrUtf8Csv(String format) throws Exception {
        Jwt analyst = subject("10101");
        MockHttpServletRequestBuilder request = get(PATH, "101").with(jwt().jwt(analyst));
        if (format != null) {
            request.param("format", format);
        }
        byte[] file = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        verify(authorization).check(analyst, "101", DOWNLOAD_TEMPLATE);
        List<String> headers = new ArrayList<>();
        Function<List<String>, Map<Integer, String>> readHeaders = columns -> {
            headers.addAll(columns);
            return Collections.emptyMap();
        };
        try (ByteArrayInputStream input = new ByteArrayInputStream(file)) {
            if ("csv".equals(format)) {
                new CsvImportParser().parse(input, Integer.MAX_VALUE, readHeaders);
            } else {
                new ExcelImportParser().parse(input, Integer.MAX_VALUE, readHeaders);
            }
        }
        List<String> expected = json.readTree(Paths.get("..", "..", "tests", "fixtures", "imports", "mapping-cases.json")
                .toFile()).required("columns").required("standard").findValuesAsText("sourceName");
        assertThat(headers).containsExactlyElementsOf(expected);
    }

    // Implements: [REQ-02] [AC-02], plan §3 GET import-template accepts xlsx or csv.
    @ParameterizedTest(name = "AC-02 未知模板格式 {0} 返回 400")
    @ValueSource(strings = {"xls", "pdf"})
    void rejectsUnknownTemplateFormat(String format) throws Exception {
        mvc.perform(get(PATH, "101").param("format", format).with(jwt().jwt(subject("10101"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }

    // Implements: [REQ-01] [REQ-02] [AC-25]
    @ParameterizedTest(name = "AC-25 {0} 请求范围 {2} 的 {3} 模板被拒绝")
    @CsvSource({"教师,10102,101,xlsx", "范围外的数据分析员,10101,102,csv"})
    void refusesDownloadWhenRoleOrScopeIsDenied(String role, String subjectId, String scopeId, String format) throws Exception {
        Jwt caller = subject(subjectId);
        doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(authorization).check(caller, scopeId, DOWNLOAD_TEMPLATE);
        mvc.perform(get(PATH, scopeId).param("format", format).with(jwt().jwt(caller)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION));
        verify(authorization).check(caller, scopeId, DOWNLOAD_TEMPLATE);
    }

    // Implements: [REQ-01] [AC-25]
    @Test
    @DisplayName("AC-25 未登录下载模板返回 401")
    void requiresAuthenticationBeforeCheckingDownloadPermission() throws Exception {
        mvc.perform(get(PATH, "101")).andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION));
        verifyNoInteractions(authorization);
    }

    private static Jwt subject(String id) {
        return Jwt.withTokenValue("synthetic-template-" + id).header("alg", "RS256").subject(id).build();
    }
}
