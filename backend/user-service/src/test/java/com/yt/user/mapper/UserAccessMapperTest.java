package com.yt.user.mapper;

import com.yt.user.UserApplication;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.mapper.UserAccessMapper.UserAccount;
import com.yt.user.security.TokenService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

@SpringBootTest(classes = UserApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.main.web-application-type=none")
@ActiveProfiles("test")
@Transactional
@MockBean(TokenService.class)
@EnabledIfEnvironmentVariable(named = "USER_DB_TEST_URL", matches = ".+")
class UserAccessMapperTest {
    private static final long ANALYST_A = 10101L;
    private static final PasswordEncoder PASSWORD_ENCODER = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private static String analystAHash;
    private static String analystBHash;
    private static String teacherAHash;

    @Autowired
    private UserAccessMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeAll
    static void prepareSyntheticPasswordHashes() {
        analystAHash = PASSWORD_ENCODER.encode(testPassword("SYNTHETIC_ANALYST_A_PASSWORD"));
        analystBHash = PASSWORD_ENCODER.encode(testPassword("SYNTHETIC_ANALYST_B_PASSWORD"));
        teacherAHash = PASSWORD_ENCODER.encode(testPassword("SYNTHETIC_TEACHER_A_PASSWORD"));
    }

    @BeforeEach
    void verifyDatabaseAndLoadSyntheticAccounts() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("user_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        assertThat(jdbc.queryForList("SELECT DISTINCT ENGINE FROM information_schema.TABLES "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'", String.class))
                .containsExactly("InnoDB");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account", Integer.class))
                .as("empty test baseline before seed").isZero();

        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try (PreparedStatement passwords = connection.prepareStatement(
                    "SET @analyst_a_password_hash = ?, @analyst_b_password_hash = ?, @teacher_a_password_hash = ?")) {
                passwords.setString(1, analystAHash);
                passwords.setString(2, analystBHash);
                passwords.setString(3, teacherAHash);
                passwords.execute();
            }
            ScriptUtils.executeSqlScript(connection,
                    new EncodedResource(new ClassPathResource("fixtures/accounts.sql"), StandardCharsets.UTF_8));
            return null;
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_account", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_role", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scope_grant", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM revoked_token", Integer.class)).isZero();
    }

    // Implements: [REQ-01] [AC-25] exact login identity and stored password hash.
    @Test
    @DisplayName("AC-25 按精确用户名查出合成账号及可验证的凭据哈希")
    void findsAccountByExactUsername() {
        UserAccount account = assertDoesNotThrow(() -> mapper.findAccountByUsername("synthetic-analyst-a"),
                "用户名查询必须执行").orElseThrow(AssertionError::new);

        assertThat(account.getId()).isEqualTo(ANALYST_A);
        assertThat(account.getUsername()).isEqualTo("synthetic-analyst-a");
        assertThat(account.getStatus()).isEqualTo("ACTIVE");
        assertThat(account.getPasswordHash()).startsWith("{bcrypt}");
        assertThat(PASSWORD_ENCODER.matches(testPassword("SYNTHETIC_ANALYST_A_PASSWORD"), account.getPasswordHash())).isTrue();
        assertThat(mapper.findAccountByUsername("SYNTHETIC-ANALYST-A")).isEmpty();
        assertThat(mapper.findAccountByUsername("synthetic-analyst-a ")).isEmpty();
        assertThat(mapper.findAccountByUsername("unknown-account")).isEmpty();
    }

    // Implements: [REQ-01] [AC-25] identify current roles and independent authorized scopes.
    @ParameterizedTest(name = "AC-25 主体 {0} 只有预置角色 {1} 和授权范围 {2}")
    @CsvSource({"10101,DATA_ANALYST,101,合成授权范围甲", "10201,DATA_ANALYST,102,合成授权范围乙",
            "10102,TEACHER,101,合成授权范围甲"})
    void distinguishesRoleAndScopeBySubject(long userId, String role, long scopeId, String scopeLabel) {
        UserAccess access = bySubject(userId);

        assertThat(access.getUserId()).isEqualTo(userId);
        assertThat(access.getStatus()).isEqualTo("ACTIVE");
        assertThat(access.getRoles()).containsExactly(role);
        assertThat(access.getScopes()).extracting(AuthorizationScope::getId).containsExactly(scopeId);
        assertThat(access.getScopes()).extracting(AuthorizationScope::getLabel).containsExactly(scopeLabel);
    }

    // Implements: [REQ-01] [AC-25] distinguish a disabled account from a missing subject.
    @Test
    @DisplayName("AC-25 停用账号的当前状态与未知主体可区分")
    void distinguishesDisabledAccountFromUnknownSubject() {
        assertThat(bySubject(ANALYST_A).getStatus()).isEqualTo("ACTIVE");
        assertThat(jdbc.update("UPDATE user_account SET status = 'DISABLED' WHERE id = ?", ANALYST_A)).isOne();

        assertThat(bySubject(ANALYST_A).getStatus()).isEqualTo("DISABLED");
        assertThat(mapper.findUserAccessBySubject(99999L)).isEmpty();
    }

    // Implements: [REQ-01] [AC-25] only the exact revoked token ID is matched.
    @Test
    @DisplayName("AC-25 同一主体的已撤销令牌按字节精确区分")
    void readsCurrentTokenRevocationByExactId() {
        byte[] tokenId = token("Synthetic-Token-A");
        assertThat(byToken(tokenId).isTokenRevoked()).isFalse();
        assertThat(jdbc.update("INSERT INTO revoked_token (token_id, user_id, expires_at) VALUES (?, ?, ?)",
                tokenId, ANALYST_A, "2030-01-01 00:00:00.123456")).isOne();

        UserAccess revoked = byToken(tokenId);
        assertThat(revoked.isTokenRevoked()).isTrue();
        assertThat(revoked.getRoles()).containsExactly("DATA_ANALYST");
        assertThat(revoked.getScopes()).extracting(AuthorizationScope::getId).containsExactly(101L);
        assertThat(byToken(token("synthetic-token-a")).isTokenRevoked()).isFalse();
        assertThat(byToken(token("Synthetic-Token-A ")).isTokenRevoked()).isFalse();
        assertThat(mapper.findUserAccessByToken(99999L, tokenId)).isEmpty();
    }

    // Implements: [REQ-01] [AC-25] persist the active subject's original UTC expiration once per token ID.
    @Test
    @DisplayName("AC-25 撤销记录保留原 UTC 到期时间，拒绝重复令牌与非启用主体")
    void writesRevocationOnceForAnActiveSubject() {
        byte[] tokenId = token("Synthetic-Session-Revocation");
        LocalDateTime expiresAt = LocalDateTime.parse("2026-11-27T06:15:00");

        assertThat(mapper.insertRevokedToken(ANALYST_A, tokenId, expiresAt)).isOne();
        assertThat(jdbc.queryForObject("SELECT expires_at FROM revoked_token WHERE token_id = ?",
                LocalDateTime.class, tokenId)).isEqualTo(expiresAt);
        assertThat(byToken(tokenId).isTokenRevoked()).isTrue();
        assertThatThrownBy(() -> mapper.insertRevokedToken(ANALYST_A, tokenId, expiresAt))
                .isInstanceOf(DuplicateKeyException.class);

        assertThat(jdbc.update("UPDATE user_account SET status = 'DISABLED' WHERE id = ?", ANALYST_A)).isOne();
        assertThat(mapper.insertRevokedToken(ANALYST_A, token("another-token"), expiresAt)).isZero();
        assertThat(mapper.insertRevokedToken(99999L, token("unknown-subject-token"), expiresAt)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM revoked_token", Integer.class)).isOne();
    }

    // Implements: [REQ-01] [AC-25] current role and scope rows remain distinct after authorization changes.
    @Test
    @DisplayName("AC-25 多角色多范围结果去重，撤权后重新查询当前授权")
    void observesRoleAndScopeRemovalWithoutDuplicatingGrants() {
        jdbc.update("INSERT INTO user_role (user_id, role_code) VALUES (?, 'TEACHER')", ANALYST_A);
        jdbc.update("INSERT INTO scope_grant (user_id, scope_id) VALUES (?, 102)", ANALYST_A);
        UserAccess expanded = bySubject(ANALYST_A);
        assertThat(expanded.getRoles()).containsExactly("DATA_ANALYST", "TEACHER");
        assertThat(expanded.getScopes()).extracting(AuthorizationScope::getId).containsExactly(101L, 102L);

        jdbc.update("DELETE FROM user_role WHERE user_id = ?", ANALYST_A);
        jdbc.update("DELETE FROM scope_grant WHERE user_id = ?", ANALYST_A);
        UserAccess removed = bySubject(ANALYST_A);
        assertThat(removed.getRoles()).isEmpty();
        assertThat(removed.getScopes()).isEmpty();
    }

    private UserAccess bySubject(long userId) {
        return assertDoesNotThrow(() -> mapper.findUserAccessBySubject(userId), "主体授权查询必须执行")
                .orElseThrow(AssertionError::new);
    }

    private UserAccess byToken(byte[] tokenId) {
        return assertDoesNotThrow(() -> mapper.findUserAccessByToken(ANALYST_A, tokenId), "令牌授权查询必须执行")
                .orElseThrow(AssertionError::new);
    }

    private static byte[] token(String tokenId) {
        return tokenId.getBytes(StandardCharsets.UTF_8);
    }

    private static String testPassword(String variable) {
        String password = System.getenv(variable);
        assertThat(password).as(variable).isNotBlank();
        return password;
    }
}
