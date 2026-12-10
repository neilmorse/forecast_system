package com.yt.user.service;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.yt.user.mapper.UserAccessMapper;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.mapper.UserAccessMapper.UserAccount;
import com.yt.user.security.TokenService;
import com.yt.user.service.SessionService.LoginResponse;
import com.yt.user.service.SessionService.SessionView;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.util.StreamUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class SessionServiceTest {
    private static final long USER_ID = 10101L;
    private static final String USERNAME = "synthetic-analyst-a";
    private static final String PASSWORD = "synthetic-password-for-session-tests";
    private static final String ISSUER = "user-service";
    private static final String AUDIENCE = "forcast-system";
    private static final String TOKEN_ID = "synthetic-session-token-id";
    private static final Instant ISSUED_AT = Instant.parse("2026-11-27T06:00:00Z");
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private static final Instant EXPIRES_AT = ISSUED_AT.plus(LIFETIME);
    private static final LocalDateTime EXPIRES_AT_UTC = LocalDateTime.ofInstant(EXPIRES_AT, ZoneOffset.UTC);

    private static RSAPrivateCrtKey signingKey;
    private static RSAPublicKey publicKey;
    private static String passwordHash;

    private final UserAccessMapper mapper = mock(UserAccessMapper.class);

    @BeforeAll
    static void loadFixedTestKeyAndPasswordHash() throws Exception {
        KeyFactory factory = KeyFactory.getInstance("RSA");
        try (InputStream input = new ClassPathResource("fixtures/session-test-key.pkcs8").getInputStream()) {
            signingKey = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(StreamUtils.copyToByteArray(input)));
        }
        publicKey = (RSAPublicKey) factory.generatePublic(new RSAPublicKeySpec(signingKey.getModulus(), signingKey.getPublicExponent()));
        passwordHash = PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(PASSWORD);
    }

    // Implements: [REQ-01] [AC-25] credential validation and short-lived signed session token.
    @Test
    @DisplayName("AC-10/AC-25 已知账号的登录留痕，正确凭据签发含签发者、受众、到期时间和令牌 ID 的 JWT")
    void loginIssuesSignedTokenAndReturnsCurrentAuthorization() throws Exception {
        when(mapper.findAccountByUsername(USERNAME)).thenReturn(Optional.of(account("ACTIVE")));
        when(mapper.findUserAccessBySubject(USER_ID)).thenReturn(Optional.of(access("ACTIVE", "DATA_ANALYST", 101L, false)));

        SessionService sessions = serviceAt(ISSUED_AT);
        LoginResponse login = assertDoesNotThrow(() -> sessions.login(USERNAME, PASSWORD), "正确凭据应建立会话");
        verify(mapper).recordLogin(USER_ID, "SUCCESS");
        assertThat(login.getTokenType()).isEqualTo("Bearer");
        assertThat(login.getExpiresAt()).isEqualTo(EXPIRES_AT);
        assertSession(login.getSession(), "DATA_ANALYST", 101L);

        SignedJWT token = SignedJWT.parse(login.getAccessToken());
        assertThat(token.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.RS256);
        assertThat(token.verify(new RSASSAVerifier(publicKey))).isTrue();
        JWTClaimsSet claims = token.getJWTClaimsSet();
        assertThat(claims.getIssuer()).isEqualTo(ISSUER);
        assertThat(claims.getAudience()).containsExactly(AUDIENCE);
        assertThat(claims.getSubject()).isEqualTo(Long.toString(USER_ID));
        assertThat(claims.getIssueTime().toInstant()).isEqualTo(ISSUED_AT);
        assertThat(claims.getExpirationTime().toInstant()).isEqualTo(EXPIRES_AT);
        assertThat(claims.getJWTID()).isNotBlank();
        assertThat(claims.getClaims()).doesNotContainKeys("roles", "scopes", "password", "passwordHash");
        JWTClaimsSet next = SignedJWT.parse(sessions.login(USERNAME, PASSWORD).getAccessToken()).getJWTClaimsSet();
        assertThat(next.getJWTID()).isNotEqualTo(claims.getJWTID());
    }

    // Implements: [REQ-01] [AC-25] invalid credentials do not yield a session or reveal identity.
    @ParameterizedTest(name = "AC-10/AC-25 凭据失败 {0} 返回相同认证错误")
    @CsvSource({"错误密码,ACTIVE", "未知账号,MISSING", "停用账号,DISABLED"})
    void invalidCredentialsHaveTheSameFailure(String scenario, String status) {
        Optional<UserAccount> account = "MISSING".equals(status) ? Optional.empty() : Optional.of(account(status));
        when(mapper.findAccountByUsername(USERNAME)).thenReturn(account);
        String password = "错误密码".equals(scenario) ? "wrong-password" : PASSWORD;

        assertThatThrownBy(() -> serviceAt(ISSUED_AT).login(USERNAME, password))
                .isInstanceOf(BadCredentialsException.class).hasMessage("Invalid credentials");
        verify(mapper).findAccountByUsername(USERNAME);
        if (account.isPresent()) verify(mapper).recordLogin(USER_ID, "DENIED");
        verifyNoMoreInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25] successful queries reflect current roles and authorized scopes.
    @Test
    @DisplayName("AC-25 会话每次查询当前角色及范围，反映授权变动")
    void currentSessionRereadsRoleAndScopeChanges() throws Exception {
        when(mapper.findUserAccessByToken(USER_ID, tokenId())).thenReturn(
                Optional.of(access("ACTIVE", "DATA_ANALYST", 101L, false)),
                Optional.of(access("ACTIVE", "TEACHER", 102L, false)));
        SessionService sessions = serviceAt(ISSUED_AT);
        String token = sign(claims());

        SessionView first = assertDoesNotThrow(() -> sessions.currentSession(token), "有效令牌应查到会话");
        assertSession(first, "DATA_ANALYST", 101L);
        assertSession(sessions.currentSession(token), "TEACHER", 102L);
        assertSession(first, "DATA_ANALYST", 101L);
    }

    // Implements: [REQ-01] [AC-25] invalid current account status rejects an otherwise valid JWT.
    @ParameterizedTest(name = "AC-25 当前账号状态 {0} 拒绝会话查询")
    @ValueSource(strings = {"DISABLED", "MISSING"})
    void inactiveOrMissingSubjectCannotQuerySession(String status) throws Exception {
        when(mapper.findUserAccessByToken(USER_ID, tokenId())).thenReturn("MISSING".equals(status)
                ? Optional.empty() : Optional.of(access(status, "DATA_ANALYST", 101L, false)));
        String token = sign(claims());

        assertThatThrownBy(() -> serviceAt(ISSUED_AT).currentSession(token)).isInstanceOf(BadCredentialsException.class);
    }

    // Implements: [REQ-01] [AC-25] expiration is exclusive at the exact expiry instant.
    @ParameterizedTest(name = "AC-25 到期边界偏移 {0} 秒，是否可查询 {1}")
    @CsvSource({"-1,true", "0,false", "1,false"})
    void expirationUsesFixedClock(long secondsFromExpiry, boolean valid) throws Exception {
        SessionService sessions = serviceAt(EXPIRES_AT.plusSeconds(secondsFromExpiry));
        String token = sign(claims());
        if (valid) {
            when(mapper.findUserAccessByToken(USER_ID, tokenId()))
                    .thenReturn(Optional.of(access("ACTIVE", "DATA_ANALYST", 101L, false)));
            assertDoesNotThrow(() -> sessions.currentSession(token), "到期前令牌仍有效");
        } else {
            assertThatThrownBy(() -> sessions.currentSession(token)).isInstanceOf(BadCredentialsException.class);
            verifyNoInteractions(mapper);
        }
    }

    // Implements: [REQ-01] [AC-25] signature and required token claims are checked before user data lookup.
    @ParameterizedTest(name = "AC-25 拒绝无效 JWT 场景 {0}")
    @ValueSource(strings = {"signature", "issuer", "audience", "id", "expiration", "subject", "malformed"})
    void invalidTokenDoesNotReadAuthorization(String defect) throws Exception {
        String token = invalidToken(defect);
        assertThatThrownBy(() -> serviceAt(ISSUED_AT).currentSession(token)).isInstanceOf(BadCredentialsException.class);
        verifyNoInteractions(mapper);
    }

    // Implements: [REQ-01] [AC-25] logout persists the token ID and prevents subsequent session queries.
    @Test
    @DisplayName("AC-25 登出保留令牌 ID 和原到期时间，随后查询和再次登出被拒绝")
    void logoutRevokesTokenAndLaterUseIsRejected() throws Exception {
        AtomicBoolean revoked = new AtomicBoolean();
        when(mapper.findUserAccessByToken(USER_ID, tokenId())).thenAnswer(invocation ->
                Optional.of(access("ACTIVE", "DATA_ANALYST", 101L, revoked.get())));
        when(mapper.insertRevokedToken(USER_ID, tokenId(), EXPIRES_AT_UTC)).thenAnswer(invocation -> {
            revoked.set(true);
            return 1;
        });
        SessionService sessions = serviceAt(ISSUED_AT);
        String token = sign(claims());

        assertDoesNotThrow(() -> sessions.logout(token), "有效令牌应成功撤销");
        assertThatThrownBy(() -> sessions.currentSession(token)).isInstanceOf(BadCredentialsException.class);
        assertThatThrownBy(() -> sessions.logout(token)).isInstanceOf(BadCredentialsException.class);
        verify(mapper).insertRevokedToken(USER_ID, tokenId(), EXPIRES_AT_UTC);
    }

    // Implements: [REQ-01] [AC-25] state changes during logout must surface as authentication failures.
    @ParameterizedTest(name = "AC-25 登出写入遇到 {0} 时拒绝会话")
    @ValueSource(strings = {"concurrent-revocation", "inactive-account"})
    void logoutRejectsConcurrentRevocationOrAccountDisablement(String conflict) throws Exception {
        when(mapper.findUserAccessByToken(USER_ID, tokenId()))
                .thenReturn(Optional.of(access("ACTIVE", "DATA_ANALYST", 101L, false)));
        if ("concurrent-revocation".equals(conflict)) {
            when(mapper.insertRevokedToken(USER_ID, tokenId(), EXPIRES_AT_UTC)).thenThrow(new DuplicateKeyException("token ID"));
        } else {
            when(mapper.insertRevokedToken(USER_ID, tokenId(), EXPIRES_AT_UTC)).thenReturn(0);
        }
        String token = sign(claims());

        assertThatThrownBy(() -> serviceAt(ISSUED_AT).logout(token)).isInstanceOf(BadCredentialsException.class);
    }

    // Implements: [REQ-01] [AC-25] an unavailable database does not produce a session or hide the failure.
    @Test
    @DisplayName("AC-25 当前授权查询不可用时显式传播数据库异常")
    void databaseFailureRemainsExplicit() throws Exception {
        DataAccessResourceFailureException failure = new DataAccessResourceFailureException("user_db unavailable");
        when(mapper.findUserAccessByToken(USER_ID, tokenId())).thenThrow(failure);
        String token = sign(claims());

        assertThatThrownBy(() -> serviceAt(ISSUED_AT).currentSession(token)).isSameAs(failure);
    }

    private SessionService serviceAt(Instant now) {
        return new SessionService(mapper, new TokenService(signingKey, Clock.fixed(now, ZoneOffset.UTC), ISSUER, AUDIENCE, LIFETIME));
    }

    private static UserAccount account(String status) {
        UserAccount account = new UserAccount();
        MetaObject fields = SystemMetaObject.forObject(account);
        fields.setValue("id", USER_ID);
        fields.setValue("passwordHash", passwordHash);
        fields.setValue("status", status);
        return account;
    }

    private static UserAccess access(String status, String role, long scopeId, boolean revoked) {
        AuthorizationScope scope = new AuthorizationScope();
        MetaObject scopeFields = SystemMetaObject.forObject(scope);
        scopeFields.setValue("id", scopeId);
        scopeFields.setValue("label", "合成授权范围 " + scopeId);
        UserAccess access = new UserAccess();
        MetaObject accessFields = SystemMetaObject.forObject(access);
        accessFields.setValue("userId", USER_ID);
        accessFields.setValue("status", status);
        accessFields.setValue("roles", Collections.singletonList(role));
        accessFields.setValue("scopes", Collections.singletonList(scope));
        accessFields.setValue("tokenRevoked", revoked);
        return access;
    }

    private static void assertSession(SessionView session, String role, long scopeId) {
        assertThat(session.getUserId()).isEqualTo(USER_ID);
        assertThat(session.getRoles()).containsExactly(role);
        assertThat(session.getScopes()).extracting(AuthorizationScope::getId).containsExactly(scopeId);
        assertThat(session.getScopes()).extracting(AuthorizationScope::getLabel).containsExactly("合成授权范围 " + scopeId);
    }

    private static JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer(ISSUER).audience(AUDIENCE).subject(Long.toString(USER_ID))
                .issueTime(Date.from(ISSUED_AT)).expirationTime(Date.from(EXPIRES_AT)).jwtID(TOKEN_ID);
    }

    private static String sign(JWTClaimsSet.Builder claims) throws Exception {
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims.build());
        token.sign(new RSASSASigner(signingKey));
        return token.serialize();
    }

    private static String invalidToken(String defect) throws Exception {
        switch (defect) {
            case "issuer": return sign(claims().issuer("another-issuer"));
            case "audience": return sign(claims().audience("another-audience"));
            case "id": return sign(claims().jwtID(" "));
            case "expiration": return sign(claims().expirationTime(null));
            case "subject": return sign(claims().subject("0"));
            case "malformed": return "not-a-jwt";
            case "signature":
                String token = sign(claims());
                int signatureStart = token.lastIndexOf('.') + 1;
                byte[] signature = Base64.getUrlDecoder().decode(token.substring(signatureStart));
                signature[0] ^= 1;
                return token.substring(0, signatureStart) + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
            default: throw new IllegalArgumentException(defect);
        }
    }

    private static byte[] tokenId() {
        return TOKEN_ID.getBytes(StandardCharsets.UTF_8);
    }
}
