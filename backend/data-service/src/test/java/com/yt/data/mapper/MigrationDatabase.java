package com.yt.data.mapper;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.testcontainers.containers.GenericContainer;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31]
public final class MigrationDatabase {
    private MigrationDatabase() {
    }

    public static GenericContainer<?> start() {
        GenericContainer<?> database = new GenericContainer<>("mysql:8.4")
                .withEnv("MYSQL_DATABASE", "data_db")
                .withEnv("MYSQL_USER", "data_service")
                .withEnv("MYSQL_PASSWORD", UUID.randomUUID().toString())
                .withEnv("MYSQL_RANDOM_ROOT_PASSWORD", "yes")
                .withTmpFs(Collections.singletonMap("/var/lib/mysql", "rw"))
                .withExposedPorts(3306);
        database.start();
        return database;
    }

    public static JdbcTemplate connect(GenericContainer<?> database) {
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:mysql://" + database.getHost() + ":" + database.getMappedPort(3306)
                        + "/data_db?allowPublicKeyRetrieval=true&useSSL=false", "data_service", database.getEnvMap().get("MYSQL_PASSWORD")));
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        assertThat(jdbc.queryForObject("SELECT @@default_storage_engine", String.class)).isEqualTo("InnoDB");
        return jdbc;
    }

    public static void installV006(JdbcTemplate jdbc) throws SQLException {
        for (String name : new String[]{"V001__scope_and_source", "V002__batch_and_publication",
                "V002_1__import_row_source_missing", "V003__publication_identity", "V004__preview_changes",
                "V005__successful_import", "V006__confirmations"}) {
            script(jdbc, "db/migration/" + name + ".sql");
        }
    }

    public static void seed(JdbcTemplate jdbc) throws SQLException {
        script(jdbc, "fixtures/scopes.sql");
        script(jdbc, "fixtures/v006_batches.sql");
    }

    public static void script(JdbcTemplate jdbc, String path) throws SQLException {
        try (Connection connection = jdbc.getDataSource().getConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new ClassPathResource(path), StandardCharsets.UTF_8));
        }
    }

    static void assertTerminalResults(JdbcTemplate jdbc) {
        assertThat(jdbc.queryForList("SELECT CONCAT(id, ':', status, ':', completed_at) FROM import_batch WHERE scope_id=101 "
                + "AND id IN (10,11,12) ORDER BY id", String.class)).containsExactly(
                        "10:COMMITTED:2026-11-26 08:10:00.000000", "11:COMMITTED:2026-11-26 09:10:00.000000",
                        "12:REJECTED:2026-11-26 10:01:00.000000");
        assertThat(jdbc.queryForList("SELECT CONCAT(batch_id, ':', `row_number`, ':', source_id, ':', provenance, ':', "
                + "IFNULL(action, JSON_UNQUOTE(JSON_EXTRACT(issues, '$[0].code')))) FROM import_row "
                + "WHERE scope_id=101 AND batch_id IN (10,11,12) ORDER BY batch_id", String.class))
                .containsExactly("10:2:201:合成交付第 10 条:INSERT", "11:2:201:合成交付第 11 条:UPDATE",
                        "12:2:201:合成交付第 12 条:INVALID_FIELD");
        assertThat(jdbc.queryForList("SELECT CONCAT(batch_id, ':', DATE_FORMAT(obtained_at, '%Y-%m-%d %H:%i:%s'), ':', original_url) "
                + "FROM publication_source WHERE scope_id=101 AND publication_id=21 ORDER BY batch_id", String.class))
                .containsExactly("10:2026-11-26 07:50:00:https://recruitment.example.test/v006/21",
                        "11:2026-11-26 08:50:00:https://recruitment.example.test/v006/21");
        assertThat(jdbc.queryForList("SELECT CONCAT(p.company_name, ':', p.job_title, ':', p.headcount, ':', s.provenance) "
                + "FROM recruitment_publication p JOIN publication_source s ON p.scope_id=s.scope_id AND p.id=s.publication_id "
                + "WHERE p.scope_id=101 AND p.id=21 AND s.batch_id=11 AND s.`row_number`=2", String.class))
                .containsExactly("合成企业甲:采购员:5:合成交付第 11 条");
        assertThat(jdbc.queryForList("SELECT CONCAT(field_code, ':', IFNULL(previous_value,'-'), ':', proposed_value, ':', "
                + "basis, ':', confirmed_by, ':', TIME(confirmed_at)) FROM import_field_change WHERE scope_id=101 "
                + "AND batch_id=11 AND `row_number`=2", String.class))
                .containsExactly("headcount:-:5:已复核合成交付第 11 条:10101:09:08:00.000000");
        assertThat(jdbc.queryForList("SELECT CONCAT(scope_id, ':', batch_id, ':', HEX(file_digest)) FROM successful_import "
                + "ORDER BY batch_id", String.class)).containsExactly(
                "101:10:F9077D87DFF2F4769D7E3A13CFDD517CCAFDF436EBACC3A58A0A71BBAC146117",
                "101:11:9F792A272E0CB38018C5BE3605448D6A6FE49F81C1C7A8661CDA14A9521F86DD");
    }
}
