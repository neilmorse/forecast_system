package com.yt.data.mapper;

import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

class MappingMigrationTest {
    // Implements: [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31]
    @DisplayName("AC-19/29/30/31 空库起建与 V006 升级均支持列映射，保留旧结果并撤销旧预览提交资格")
    @ParameterizedTest(name = "{displayName} · {0}")
    @ValueSource(strings = {"空库", "V006 历史批次"})
    void mappingMigrationPreservesResultsAndInvalidatesLegacyPreviews(String path) throws SQLException {
        try (GenericContainer<?> database = MigrationDatabase.start()) {
            JdbcTemplate jdbc = MigrationDatabase.connect(database);
            MigrationDatabase.installV006(jdbc);
            boolean hasHistory = path.equals("V006 历史批次");
            if (hasHistory) {
                MigrationDatabase.seed(jdbc);
            }
            // Run the available migration chain so T114 observes the V006 behavior until T115 supplies V007.
            String migration = "db/migration/V007__batch_column_mapping.sql";
            if (new ClassPathResource(migration).exists()) {
                MigrationDatabase.script(jdbc, migration);
            }
            assertAll(path,
                    () -> assertMappingKeys(jdbc),
                    () -> assertStateAndCompletionTime(jdbc),
                    () -> assertAnalysisColumns(jdbc),
                    () -> {
                        if (hasHistory) {
                            assertHistoricalResults(jdbc);
                        }
                    });
        }
    }

    private static void assertMappingKeys(JdbcTemplate jdbc) {
        String keys = " FROM information_schema.key_column_usage WHERE table_schema=DATABASE() "
                + "AND table_name='import_column_mapping' ";
        assertAll("列映射按范围、批次、源列位置保存",
                () -> assertThat(jdbc.queryForList("SELECT column_name" + keys
                        + "AND constraint_name='PRIMARY' ORDER BY ordinal_position", String.class))
                        .containsExactly("scope_id", "batch_id", "source_index"),
                () -> assertThat(jdbc.queryForList("SELECT GROUP_CONCAT(CONCAT(column_name, '=', referenced_column_name) "
                        + "ORDER BY ordinal_position)" + keys + "AND referenced_table_schema=DATABASE() AND "
                        + "referenced_table_name='import_batch' GROUP BY constraint_name", String.class))
                        .containsExactly("scope_id=scope_id,batch_id=id"));
    }

    private static void assertAnalysisColumns(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("SELECT CONCAT(table_name,'.',column_name) FROM information_schema.columns "
                + "WHERE table_schema=DATABASE() AND (table_name='import_batch' AND column_name IN ('file_name','processed_at') "
                + "OR table_name='recruitment_publication' AND column_name IN ('work_city','industry_category') "
                + "OR table_name='import_row' AND column_name='missing_analysis_fields')", String.class))
                .containsExactlyInAnyOrder("import_batch.file_name", "import_batch.processed_at",
                        "recruitment_publication.work_city", "recruitment_publication.industry_category", "import_row.missing_analysis_fields");
    }

    private static void assertStateAndCompletionTime(JdbcTemplate jdbc) throws SQLException {
        jdbc.update("INSERT INTO scope_control(scope_id) VALUES (9090)");
        List<String> allowed = new ArrayList<>();
        try (Connection conn = jdbc.getDataSource().getConnection();
             PreparedStatement insert = conn.prepareStatement("INSERT INTO import_batch(scope_id, uploaded_by, "
                     + "file_digest, created_at, status, completed_at) VALUES (9090, 10101, UNHEX(SHA2('probe',256)), "
                     + "'2026-11-27 08:00:00', ?, ?)")) {
            for (String state : new String[]{"MAPPING_REQUIRED", "PENDING_VALIDATION", "READY", "REVIEW_REQUIRED",
                    "COMMITTED", "REJECTED", "INVALID"}) {
                for (String completed : new String[]{null, "2026-11-27 09:00:00"}) {
                    insert.setString(1, state);
                    insert.setString(2, completed);
                    try {
                        insert.executeUpdate();
                        allowed.add(state + (completed == null ? " 未结束" : " 已结束"));
                    } catch (SQLException rejected) {
                        if (rejected.getErrorCode() != 3819) { // ER_CHECK_CONSTRAINT_VIOLATED
                            throw rejected;
                        }
                    }
                }
            }
        }
        assertThat(allowed).containsExactly("MAPPING_REQUIRED 未结束", "PENDING_VALIDATION 未结束",
                "READY 未结束", "REVIEW_REQUIRED 未结束", "COMMITTED 已结束", "REJECTED 已结束");
    }

    private static void assertHistoricalResults(JdbcTemplate jdbc) {
        assertAll("V006 历史批次",
                () -> MigrationDatabase.assertTerminalResults(jdbc),
                () -> assertThat(jdbc.queryForList("SELECT CONCAT(id, ':', status) FROM import_batch "
                        + "WHERE scope_id=101 AND id IN (13,14) ORDER BY id", String.class))
                        .containsExactly("13:MAPPING_REQUIRED", "14:MAPPING_REQUIRED"),
                () -> assertOldPreviewsCannotCommit(jdbc),
                () -> {
                    assertAnalysisColumns(jdbc);
                    assertThat(jdbc.queryForList("SELECT CONCAT(id, ':', TIME(processed_at)) FROM import_batch "
                            + "WHERE scope_id=101 AND file_name IS NULL AND DATE(processed_at)='2026-11-26' ORDER BY id", String.class))
                            .containsExactly("10:08:10:00.000000", "11:09:10:00.000000", "12:10:01:00.000000",
                                    "13:11:00:00.000000", "14:12:00:00.000000");
                    assertThat(jdbc.queryForList("SELECT batch_id FROM import_row WHERE scope_id=101 AND batch_id IN (10,11,12) "
                            + "AND missing_analysis_fields IS NULL ORDER BY batch_id", Integer.class)).containsExactly(10, 11, 12);
                });
    }

    private static void assertOldPreviewsCannotCommit(JdbcTemplate jdbc) {
        Configuration config = new Configuration(new Environment("migration", new JdbcTransactionFactory(), jdbc.getDataSource()));
        config.addMapper(ImportBatchMapper.class);
        try (SqlSession session = new SqlSessionFactoryBuilder().build(config).openSession(false)) {
            ImportBatchMapper batches = session.getMapper(ImportBatchMapper.class);
            LocalDateTime now = LocalDateTime.of(2026, 11, 27, 9, 0);
            int ready = batches.commitBatch(101, 13, 2, now);
            int review = batches.commitBatch(101, 14, 1, now);
            session.rollback();
            assertThat(new int[]{ready, review}).as("使用旧预览修订号提交时生效的批次数").containsExactly(0, 0);
        }
    }
}
