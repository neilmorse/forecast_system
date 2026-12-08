package com.yt.data.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyBatchFixtureTest {
    // Implements: [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31]
    @Test
    @DisplayName("AC-19/29/30/31 重建 V006 后可按批次核对正式值、出处、核验依据和成功文件键")
    void freshV006DatabasesHaveTheSameFourLegacyBatches() throws SQLException {
        for (int build = 0; build < 2; build++) {
            try (GenericContainer<?> database = MigrationDatabase.start()) {
                JdbcTemplate jdbc = MigrationDatabase.connect(database);
                MigrationDatabase.installV006(jdbc);
                MigrationDatabase.seed(jdbc);
                assertThat(jdbc.queryForList("SELECT status FROM import_batch WHERE id BETWEEN 11 AND 14 ORDER BY id", String.class))
                        .containsExactly("COMMITTED", "REJECTED", "READY", "REVIEW_REQUIRED");
                assertThat(jdbc.queryForList("SELECT CONCAT(id, ':', revision, ':', TIME(created_at), ':', "
                        + "IFNULL(TIME(completed_at), '-')) FROM import_batch WHERE id BETWEEN 11 AND 14 ORDER BY id", String.class))
                        .containsExactly("11:2:09:00:00.000000:09:10:00.000000", "12:1:10:00:00.000000:10:01:00.000000",
                                "13:2:11:00:00.000000:-", "14:1:12:00:00.000000:-");
                MigrationDatabase.assertTerminalResults(jdbc);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM scope_source_policy WHERE scope_id=101 AND source_id=201 "
                        + "AND can_acquire=1 AND JSON_CONTAINS(retain_fields, JSON_QUOTE('confirmationBasis')) "
                        + "AND JSON_CONTAINS(display_fields, JSON_QUOTE('confirmationBasis'))", Integer.class)).isOne();
                assertThat(jdbc.queryForList("SELECT CONCAT(r.batch_id, ':', r.provenance, ':', r.action) FROM import_row r "
                        + "WHERE batch_id IN (13,14) ORDER BY batch_id", String.class))
                        .containsExactly("13:合成交付第 13 条:UPDATE", "14:合成交付第 14 条:UPDATE");
                assertThat(jdbc.queryForList("SELECT CONCAT(batch_id, ':', proposed_value, ':', IFNULL(basis, '-')) "
                        + "FROM import_field_change WHERE batch_id IN (13,14) ORDER BY batch_id", String.class))
                        .containsExactly("13:6:已复核合成交付第 13 条", "14:7:-");
            }
        }
    }
}
