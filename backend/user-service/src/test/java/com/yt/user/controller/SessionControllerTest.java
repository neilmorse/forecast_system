package com.yt.user.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.user.mapper.UserAccessMapper;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.mapper.UserAccessMapper.UserAccount;
import com.yt.user.security.TokenService;
import com.yt.user.service.SessionService;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.util.StreamUtils;

import java.io.InputStream;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = SessionController.class, includeFilters = {
        @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = SessionService.class),
        @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = {"com\\.yt\\.user\\.controller\\.SessionDtoMapperImpl", "com\\.yt\\.user\\.security\\.SessionSecurity"})
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class SessionControllerTest {
    private static final String SESSION = "/api/session";
    private static final Instant NOW = Instant.parse("2026-11-27T06:00:00Z");
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private static final ObjectMapper JSON = new ObjectMapper();

    private static ObjectNode loginRequest;
    private static ObjectNode loginResponse;
    private static TokenService fixedTokens;
    private static String expiredToken;
    private static long userId;
    private static String passwordHash;

    @Autowired
    private MockMvc mvc;

    @MockBean
    private UserAccessMapper mapper;

    @MockBean
    private TokenService tokens;

    @BeforeAll
    static void loadSessionContractAndSigningKey() throws Exception {
        JsonNode contract = JSON.readTree(Paths.get("..", "..", "tests", "fixtures", "contracts", "session.json").toFile());
        loginRequest = (ObjectNode) contract.get("loginRequest");
        loginResponse = (ObjectNode) contract.get("loginResponse");
        userId = Long.parseLong(loginResponse.get("session").get("userId").textValue());
        passwordHash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(loginRequest.get("password").textValue());

        try (InputStream input = new ClassPathResource("fixtures/session-test-key.pkcs8").getInputStream()) {
            RSAPrivateCrtKey key = (RSAPrivateCrtKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(StreamUtils.copyToByteArray(input)));
            fixedTokens = tokenServiceAt(key, NOW);
            expiredToken = tokenServiceAt(key, NOW.minus(LIFETIME)).issue(userId).getAccessToken();
        }
    }

    @BeforeEach
    void prepareAccountAndCurrentAuthorization() {
        String username = loginRequest.get("username").textValue();
        UserAccount account = new UserAccount();
        MetaObject fields = SystemMetaObject.forObject(account);
        fields.setValue("id", userId);
        fields.setValue("username", username);
        fields.setValue("passwordHash", passwordHash);
        fields.setValue("status", "ACTIVE");
        when(mapper.findAccountByUsername(username)).thenReturn(Optional.of(account));
        when(mapper.findUserAccessBySubject(userId)).thenReturn(Optional.of(userAccess(false)));

        AtomicBoolean revoked = new AtomicBoolean();
        when(mapper.findUserAccessByToken(eq(userId), any(byte[].class)))
                .thenAnswer(invocation -> Optional.of(userAccess(revoked.get())));
        when(mapper.insertRevokedToken(eq(userId), any(byte[].class), any(LocalDateTime.class)))
                .thenAnswer(invocation -> revoked.compareAndSet(false, true) ? 1 : 0);
        when(tokens.issue(userId)).thenAnswer(invocation -> fixedTokens.issue(userId));
        when(tokens.verify(anyString())).thenAnswer(invocation -> fixedTokens.verify(invocation.getArgument(0)));
    }

    // Implements: [REQ-01] [AC-25], plan §3 POST /api/session response.
    @Test
    @DisplayName("AC-25 登录返回 200、Bearer、到期时间和共享会话结构，并禁止缓存")
    void loginReturnsBearerAndSessionFromSharedContract() throws Exception {
        MvcResult response = mvc.perform(post(SESSION).contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON).content(loginRequest.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        JsonNode body = JSON.readTree(response.getResponse().getContentAsByteArray());
        String token = body.path("accessToken").textValue();
        assertThat(token).isNotBlank();
        assertThat(fixedTokens.verify(token).getUserId()).isEqualTo(userId);
        ObjectNode expected = loginResponse.deepCopy();
        expected.put("accessToken", token);
        assertThat(body).isEqualTo(expected);
    }

    // Implements: [REQ-01] [AC-25], plan §3 GET /api/session response.
    @Test
    @DisplayName("AC-25 有效 Bearer 查询返回 200 和共享会话结构，并禁止缓存")
    void getReturnsCurrentSessionFromSharedContract() throws Exception {
        MvcResult response = mvc.perform(get(SESSION).accept(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.AUTHORIZATION, bearer(fixedTokens.issue(userId).getAccessToken())))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        assertThat(JSON.readTree(response.getResponse().getContentAsByteArray())).isEqualTo(loginResponse.get("session"));
    }

    // Implements: [REQ-01] [AC-25], plan §3 DELETE /api/session response and revoked-token rejection.
    @Test
    @DisplayName("AC-25 登出返回 204 空响应并禁止缓存，同一令牌随后查询返回 401")
    void deleteRevokesCurrentBearerSession() throws Exception {
        String authorization = bearer(fixedTokens.issue(userId).getAccessToken());
        mvc.perform(delete(SESSION).accept(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isNoContent())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(content().string(""));
        mvc.perform(get(SESSION).accept(MediaType.APPLICATION_JSON).header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    // Implements: [REQ-01] [AC-25], plan §3 malformed login request status.
    @ParameterizedTest(name = "AC-25 非法登录结构 {index} 返回 400")
    @ValueSource(strings = {"{\"username\":", "{\"password\":\"synthetic\"}", "{\"username\":\"synthetic\"}",
            "{\"username\":[],\"password\":\"synthetic\"}"})
    void malformedLoginReturnsBadRequest(String body) throws Exception {
        mvc.perform(post(SESSION).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25], plan §3 invalid credentials status.
    @Test
    @DisplayName("AC-25 结构合法但密码错误时返回 401，并禁止缓存")
    void incorrectCredentialsReturnUnauthorized() throws Exception {
        ObjectNode request = loginRequest.deepCopy();
        request.put("password", "incorrect-synthetic-password");
        mvc.perform(post(SESSION).contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                        .content(request.toString()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }

    // Implements: [REQ-01] [AC-25], plan §3 absent, invalid and expired bearer authentication.
    @ParameterizedTest(name = "AC-25 {0} 遇到 {1} Bearer 返回 401")
    @CsvSource({"GET,missing", "GET,invalid", "GET,expired", "DELETE,missing", "DELETE,invalid", "DELETE,expired"})
    void protectedSessionMethodsRejectInvalidAuthentication(HttpMethod method, String authentication) throws Exception {
        MockHttpServletRequestBuilder request = request(method, SESSION).accept(MediaType.APPLICATION_JSON);
        if (!"missing".equals(authentication)) {
            request.header(HttpHeaders.AUTHORIZATION, bearer("expired".equals(authentication) ? expiredToken : "invalid-jwt"));
        }
        mvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        verifyNoInteractions(mapper);
    }

    private static TokenService tokenServiceAt(RSAPrivateCrtKey key, Instant instant) {
        return new TokenService(key, Clock.fixed(instant, ZoneOffset.UTC), "user-service", "forcast-system", LIFETIME);
    }

    private static UserAccess userAccess(boolean revoked) {
        JsonNode session = loginResponse.get("session");
        JsonNode scopeFixture = session.get("scopes").get(0);
        AuthorizationScope scope = new AuthorizationScope();
        MetaObject scopeFields = SystemMetaObject.forObject(scope);
        scopeFields.setValue("id", Long.parseLong(scopeFixture.get("id").textValue()));
        scopeFields.setValue("label", scopeFixture.get("label").textValue());

        UserAccess access = new UserAccess();
        MetaObject fields = SystemMetaObject.forObject(access);
        fields.setValue("userId", userId);
        fields.setValue("status", "ACTIVE");
        fields.setValue("roles", Collections.singletonList(session.get("roles").get(0).textValue()));
        fields.setValue("scopes", Collections.singletonList(scope));
        fields.setValue("tokenRevoked", revoked);
        return access;
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
