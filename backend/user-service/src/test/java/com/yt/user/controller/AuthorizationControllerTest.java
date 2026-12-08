package com.yt.user.controller;

import com.yt.user.mapper.UserAccessMapper;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.security.TokenService;
import com.yt.user.service.SessionService;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.StreamUtils;

import java.io.InputStream;
import java.security.KeyFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.stream.Stream;

import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AuthorizationController.class, includeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SessionService.class),
        @ComponentScan.Filter(type = FilterType.REGEX, pattern = {"com\\.yt\\.user\\.controller\\.SessionDtoMapperImpl",
                "com\\.yt\\.user\\.security\\.(SessionSecurity|InternalServiceSecurity)",
                "com\\.yt\\.user\\.service\\.AuthorizationService"})
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class AuthorizationControllerTest {
    private static final String PATH = "/internal/authorizations/check";
    private static final String PEER_CERTIFICATES = "javax.servlet.request.X509Certificate";
    private static final long USER_ID = 10101L;
    private static final long SCOPE_ID = 101L;
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private static TokenService fixedTokens;
    private static String expiredToken;

    @Autowired
    private MockMvc mvc;

    @MockBean
    private UserAccessMapper mapper;

    @MockBean
    private TokenService tokens;

    private String accessToken;
    private byte[] tokenId;

    @BeforeAll
    static void loadSigningKey() throws Exception {
        try (InputStream input = new ClassPathResource("fixtures/session-test-key.pkcs8").getInputStream()) {
            RSAPrivateCrtKey key = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(StreamUtils.copyToByteArray(input)));
            fixedTokens = tokenServiceAt(key, NOW);
            expiredToken = tokenServiceAt(key, NOW.minus(LIFETIME)).issue(USER_ID).getAccessToken();
        }
    }

    @BeforeEach
    void prepareCurrentJwtAndGrant() {
        accessToken = fixedTokens.issue(USER_ID).getAccessToken();
        tokenId = fixedTokens.verify(accessToken).getTokenId();
        when(tokens.verify(anyString())).thenAnswer(invocation -> fixedTokens.verify(invocation.getArgument(0)));
        when(mapper.findUserAccessByToken(eq(USER_ID), aryEq(tokenId)))
                .thenReturn(Optional.of(access("ACTIVE", "DATA_ANALYST", SCOPE_ID, false)));
    }

    static Stream<String> importActions() {
        return Stream.of("DOWNLOAD_TEMPLATE", "UPLOAD", "READ_MAPPING", "SAVE_MAPPING",
                "PREVIEW", "CONFIRM", "SUBMIT", "QUERY_RESULT");
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27] authorize each import step for the current analyst and scope.
    @ParameterizedTest(name = "AC-25 授权范围内的数据分析员可执行 {0}")
    @MethodSource("importActions")
    void allowsEachOperationUsingTheOriginalBearer(String action) throws Exception {
        check("101", action, accessToken).andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(tokens).verify(accessToken);
        verify(mapper).findUserAccessByToken(eq(USER_ID), aryEq(tokenId));
    }

    // Implements: [REQ-01] [AC-25] admission requires the authenticated data-service peer.
    @ParameterizedTest(name = "AC-25 缺少可信服务身份 {0} 时拒绝且不查询账号")
    @CsvSource({"false,none", "true,none", "true,gateway-service", "false,data-service"})
    void rejectsMissingOrWrongServiceIdentity(boolean secure, String peer) throws Exception {
        MockHttpServletRequestBuilder request = post(PATH).secure(secure)
                .contentType(MediaType.APPLICATION_JSON).content(body("101", "SUBMIT"))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .header("X-Client-Cert", "data-service").header("X-Service-Name", "data-service");
        if (!"none".equals(peer)) {
            request.requestAttr(PEER_CERTIFICATES, certificateChain(peer));
        }
        mvc.perform(request).andExpect(status().isForbidden()).andExpect(content().string(""));
        verifyNoInteractions(tokens, mapper);
    }

    // Implements: [REQ-01] [AC-25] invalid JWTs cannot reach the current-grant query.
    @ParameterizedTest(name = "AC-25 {0} 令牌返回 401 且不查询当前权限")
    @ValueSource(strings = {"missing", "invalid", "expired"})
    void rejectsInvalidBearerBeforeQueryingGrants(String authentication) throws Exception {
        MockHttpServletRequestBuilder request = trustedRequest(body("101", "SUBMIT"));
        if (!"missing".equals(authentication)) {
            String token = "expired".equals(authentication) ? expiredToken : "invalid-jwt";
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(content().string(""));
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25] account invalidation and revocation take effect for the same JWT.
    @ParameterizedTest(name = "AC-25 账号或令牌变为 {0} 后，同一令牌返回 401")
    @ValueSource(strings = {"missing", "disabled", "revoked"})
    void rejectsSameBearerAfterAccountOrTokenInvalidation(String change) throws Exception {
        check("101", "SUBMIT", accessToken).andExpect(status().isNoContent());
        Optional<UserAccess> current = "missing".equals(change) ? Optional.empty()
                : Optional.of(access("disabled".equals(change) ? "DISABLED" : "ACTIVE", "DATA_ANALYST",
                SCOPE_ID, "revoked".equals(change)));
        when(mapper.findUserAccessByToken(eq(USER_ID), aryEq(tokenId))).thenReturn(current);
        check("101", "SUBMIT", accessToken).andExpect(status().isUnauthorized()).andExpect(content().string(""));
        verify(mapper, times(2)).findUserAccessByToken(eq(USER_ID), aryEq(tokenId));
    }

    static Stream<Arguments> actionsAfterGrantChange() {
        return importActions().flatMap(action -> Stream.of(
                Arguments.of(action, "TEACHER", SCOPE_ID),
                Arguments.of(action, "DATA_ANALYST", 102L),
                Arguments.of(action, "none", SCOPE_ID),
                Arguments.of(action, "DATA_ANALYST", 0L)));
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27] recheck the same bearer after a role or scope change.
    @ParameterizedTest(name = "AC-25 {0} 当前角色为 {1}、授权范围为 {2} 时拒绝范围 101 的操作")
    @MethodSource("actionsAfterGrantChange")
    void rejectsChangedRoleOrScopeOnTheNextCheck(String action, String role, long scope) throws Exception {
        check("101", "SUBMIT", accessToken).andExpect(status().isNoContent());
        when(mapper.findUserAccessByToken(eq(USER_ID), aryEq(tokenId)))
                .thenReturn(Optional.of(access("ACTIVE", role, scope, false)));
        check("101", action, accessToken).andExpect(status().isForbidden()).andExpect(content().string(""));
        verify(mapper, times(2)).findUserAccessByToken(eq(USER_ID), aryEq(tokenId));
    }

    // Implements: [REQ-01] [AC-25], plan §3 reject invalid scopeId or action without a grant lookup.
    @ParameterizedTest
    @DisplayName("AC-25 无效 scopeId 或 action 返回 400 且不查询当前权限")
    @ValueSource(strings = {"{}", "{\"scopeId\":101,\"action\":\"SUBMIT\"}",
            "{\"scopeId\":\"0\",\"action\":\"SUBMIT\"}",
            "{\"scopeId\":\"9223372036854775808\",\"action\":\"SUBMIT\"}",
            "{\"scopeId\":\"101\",\"action\":\"DELETE\"}", "{\"scopeId\":"})
    void rejectsMalformedAuthorizationRequest(String body) throws Exception {
        mvc.perform(trustedRequest(body).header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isBadRequest()).andExpect(content().string(""));
        verifyNoInteractions(mapper);
    }

    private ResultActions check(String scopeId, String action, String token) throws Exception {
        return mvc.perform(trustedRequest(body(scopeId, action)).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static MockHttpServletRequestBuilder trustedRequest(String body) throws Exception {
        return post(PATH).secure(true).requestAttr(PEER_CERTIFICATES, certificateChain("data-service"))
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static X509Certificate[] certificateChain(String peer) throws Exception {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getSubjectAlternativeNames()).thenReturn(
                Collections.singletonList(Arrays.asList(2, peer)));
        return new X509Certificate[]{certificate};
    }

    private static String body(String scopeId, String action) {
        return "{\"scopeId\":\"" + scopeId + "\",\"action\":\"" + action + "\"}";
    }

    private static TokenService tokenServiceAt(RSAPrivateCrtKey key, Instant time) {
        return new TokenService(key, Clock.fixed(time, ZoneOffset.UTC), "user-service", "forcast-system", LIFETIME);
    }

    private static UserAccess access(String status, String role, long scopeId, boolean revoked) {
        AuthorizationScope scope = new AuthorizationScope();
        SystemMetaObject.forObject(scope).setValue("id", scopeId);
        UserAccess access = new UserAccess();
        MetaObject fields = SystemMetaObject.forObject(access);
        fields.setValue("userId", USER_ID);
        fields.setValue("status", status);
        fields.setValue("roles", "none".equals(role) ? Collections.emptyList() : Collections.singletonList(role));
        fields.setValue("scopes", scopeId == 0 ? Collections.emptyList() : Collections.singletonList(scope));
        fields.setValue("tokenRevoked", revoked);
        return access;
    }
}
