package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.SourceUse;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.session.TransactionIsolationLevel;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.security.access.AccessDeniedException;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SourcePolicyTest {
    private static final long SCOPE_A = 101L;
    private static final String SOURCE_A = "合成招聘公告甲";
    private static final String PRIVACY_SOURCE = "合成岗位证据来源";
    private static final String RESTRICTED_SOURCE = "合成禁止新取得来源";
    private static final String CONTACT = "analyst@example.test";
    private static final String RETAIN_FIELDS = "[\"sourceChannel\",\"provenance\",\"skillRequirements\","
            + "\"descriptionExcerpt\",\"salary\"]";
    private static final String DISPLAY_FIELDS = "[\"sourceChannel\",\"provenance\",\"skillRequirements\","
            + "\"descriptionExcerpt\",\"region\"]";

    private final SourcePolicyMapper mapper = mock(SourcePolicyMapper.class);
    private final SourcePolicy policy = new SourcePolicy(mapper, new ObjectMapper());

    @Test
    @DisplayName("AC-24 文件岗位描述保留新媒体技能原文，排除联系信息和末尾上班地址")
    void retainsBusinessUsesOfWechatInFileEvidence() {
        String duties = "负责微博、微信、论坛等新媒体的维护；负责微信营销策划和微信平台营销，熟悉微博、微信等新媒体。";
        String raw = duties + "上班地址：合成地址一号\n微信：sample_contact\n联系微信营销策划：sample_contact"
                + "\n负责微信营销策划，微信号 sample_contact\n微信营销策划：sample_contact\n邮箱：sample@example.test";
        SourceUse grant = new SourceUse(205L, true, RETAIN_FIELDS, DISPLAY_FIELDS);
        assertThat(policy.retain(grant, SourcePolicy.FILE_CHANNEL, structuredFields(), raw))
                .containsEntry("descriptionExcerpt", duties);
    }

    // Implements: [REQ-02] [INV-01] [AC-24]
    @Test
    @DisplayName("AC-24 可核对获准技能、来源标识、出处和脱敏片段，留存与展示分别裁剪")
    void retainsAndDisplaysOnlyTheFieldsAuthorizedForEachUse() {
        when(mapper.findSourceUse(SCOPE_A, PRIVACY_SOURCE))
                .thenReturn(Optional.of(new SourceUse(203L, true, RETAIN_FIELDS, DISPLAY_FIELDS)));
        assertAuthorizedProjections(policy);
    }

    // Implements: [INV-01] [AC-24]
    @ParameterizedTest(name = "AC-24 {0}")
    @MethodSource("jobDescriptions")
    void retainsOnlyTheApprovedJobEvidenceExcerpt(String scenario, String description, String excerpt) {
        when(mapper.findSourceUse(SCOPE_A, PRIVACY_SOURCE))
                .thenReturn(Optional.of(new SourceUse(203L, true, RETAIN_FIELDS, DISPLAY_FIELDS)));
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("descriptionExcerpt", CONTACT);

        Map<String, String> retained = policy.retain(SCOPE_A, PRIVACY_SOURCE, fields, description);
        Map<String, String> displayed = policy.display(SCOPE_A, PRIVACY_SOURCE, retained);

        assertThat(retained.toString()).doesNotContain(CONTACT);
        assertThat(displayed.toString()).doesNotContain(CONTACT);
        if (excerpt == null) {
            assertThat(retained).doesNotContainKey("descriptionExcerpt");
            assertThat(displayed).doesNotContainKey("descriptionExcerpt");
        } else {
            assertThat(retained).containsEntry("descriptionExcerpt", excerpt);
            assertThat(displayed).containsEntry("descriptionExcerpt", excerpt);
        }
    }

    private static Stream<Arguments> jobDescriptions() {
        return Stream.of(
                Arguments.of("多条获准技能保留顺序，独立联系行被排除",
                        "技能： 统计分析\r\n联系：" + CONTACT + "\r\n技能： 数据核验 ", "统计分析\n数据核验"),
                Arguments.of("仅有联系行时省略片段", "联系：" + CONTACT, null),
                Arguments.of("空技能行及无标签内容不能提供片段", "技能：  \n" + CONTACT, null));
    }

    // Implements: [REQ-01] [INV-01] [AC-25]
    @ParameterizedTest(name = "AC-25 范围 {0} 无权取得或查看来源 {1}")
    @CsvSource({"102,合成招聘公告甲", "101,未知来源", "999,合成招聘公告甲"})
    void deniesAcquisitionAndDisplayWithoutSourceUseInTheRequestedScope(long scopeId, String sourceChannel) {
        when(mapper.findSourceUse(scopeId, sourceChannel)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> policy.retain(scopeId, sourceChannel, structuredFields(), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> policy.display(scopeId, sourceChannel, structuredFields()))
                .isInstanceOf(AccessDeniedException.class);
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25]
    @Test
    @DisplayName("AC-24/AC-25 禁止新取得的来源仍可按许可展示既有字段")
    void deniesNewAcquisitionAndAppliesTheIndependentDisplayPermission() {
        when(mapper.findSourceUse(SCOPE_A, RESTRICTED_SOURCE)).thenReturn(
                Optional.of(new SourceUse(204L, false, RETAIN_FIELDS, "[\"skillRequirements\"]")));

        assertThatThrownBy(() -> policy.retain(SCOPE_A, RESTRICTED_SOURCE, structuredFields(), null))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(policy.display(SCOPE_A, RESTRICTED_SOURCE, structuredFields()))
                .containsOnly(entry("skillRequirements", "统计分析"));
    }

    // Implements: [INV-01] [AC-24]
    @ParameterizedTest(name = "AC-24 无效的字段白名单使投影显式失败 {0}")
    @CsvSource(delimiter = '|', value = {"{}", "[\"contact\"]", "[\"skillRequirements\",\"skillRequirements\"]", "[1]"})
    void failsExplicitlyWhenSourceUseContainsInvalidFields(String invalidFields) {
        when(mapper.findSourceUse(SCOPE_A, PRIVACY_SOURCE))
                .thenReturn(Optional.of(new SourceUse(203L, true, invalidFields, invalidFields)));

        assertThatThrownBy(() -> policy.retain(SCOPE_A, PRIVACY_SOURCE, structuredFields(), null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("203");
        assertThatThrownBy(() -> policy.display(SCOPE_A, PRIVACY_SOURCE, structuredFields()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("203");
    }

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25]
    @Test
    @DisplayName("AC-24/AC-25 从 data_db 读取预置来源用途，上传前已有可加锁的范围控制行")
    @EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
    void readsSeededSourceUsesAndLocksAnExistingScopeInMySql() throws SQLException {
        UnpooledDataSource dataSource = new UnpooledDataSource("com.mysql.cj.jdbc.Driver",
                System.getenv("DATA_DB_TEST_URL"), "data_service", System.getenv("DATA_DB_TEST_PASSWORD"));
        Configuration configuration = new Configuration(
                new Environment("data_db", new JdbcTransactionFactory(), dataSource));
        configuration.addMapper(SourcePolicyMapper.class);
        SqlSessionFactory sessions = new SqlSessionFactoryBuilder().build(configuration);

        try (SqlSession session = sessions.openSession(TransactionIsolationLevel.READ_COMMITTED);
             Connection concurrent = dataSource.getConnection();
             Statement concurrentQuery = concurrent.createStatement()) {
            Connection connection = session.getConnection();
            assertThat(connection.getCatalog()).isEqualTo("data_db");
            assertThat(connection.getMetaData().getDatabaseProductVersion()).startsWith("8.4.");
            SourcePolicyMapper persisted = session.getMapper(SourcePolicyMapper.class);
            assertThat(persisted.findSourceUse(101L, SOURCE_A)).isPresent();
            assertThat(persisted.findSourceUse(102L, "合成招聘公告乙")).isPresent();
            assertThat(persisted.findSourceUse(102L, SOURCE_A)).isEmpty();
            assertThat(persisted.findSourceUse(101L, SOURCE_A + " ")).isEmpty();
            assertAuthorizedProjections(new SourcePolicy(persisted, new ObjectMapper()));

            concurrent.setAutoCommit(false);
            assertThat(persisted.lockScope(101L)).contains(101L);
            assertThat(persisted.lockScope(999L)).isEmpty();
            assertThatThrownBy(() -> concurrentQuery.executeQuery(
                    "SELECT scope_id FROM scope_control WHERE scope_id = 101 FOR UPDATE NOWAIT"))
                    .isInstanceOfSatisfying(SQLException.class, failure -> assertThat(failure.getErrorCode())
                            .as("MySQL ER_LOCK_NOWAIT").isEqualTo(3572));
        }
    }

    private static void assertAuthorizedProjections(SourcePolicy sourcePolicy) {
        Map<String, String> retained = sourcePolicy.retain(SCOPE_A, PRIVACY_SOURCE, structuredFields(),
                "技能：统计分析\n联系：" + CONTACT);
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("sourceChannel", PRIVACY_SOURCE);
        expected.put("provenance", "合成招聘公告第 1 条");
        expected.put("skillRequirements", "统计分析");
        expected.put("descriptionExcerpt", "统计分析");
        assertThat(sourcePolicy.display(SCOPE_A, PRIVACY_SOURCE, retained)).containsExactlyInAnyOrderEntriesOf(expected);
        expected.put("salary", "10000");
        assertThat(retained).containsExactlyInAnyOrderEntriesOf(expected);
    }

    private static Map<String, String> structuredFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("sourceChannel", PRIVACY_SOURCE);
        fields.put("provenance", "合成招聘公告第 1 条");
        fields.put("skillRequirements", "统计分析");
        fields.put("salary", "10000");
        fields.put("region", "合成地区甲");
        fields.put("contact", CONTACT);
        return fields;
    }
}
