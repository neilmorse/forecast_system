package com.yt.data.controller;

import com.yt.data.mapper.MigrationDatabase;
import org.junit.jupiter.api.AfterAll;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import java.sql.SQLException;

// Implements: [AC-29] [AC-31]. Exercise the HTTP contract against records created before V007.
@DirtiesContext
abstract class MigratedImportHttpTestSupport extends ImportHttpTestSupport {
    private static GenericContainer<?> database;

    @DynamicPropertySource
    static void migrateV006Records(DynamicPropertyRegistry properties) throws SQLException {
        database = MigrationDatabase.start();
        JdbcTemplate db = MigrationDatabase.connect(database);
        MigrationDatabase.installV006(db);
        MigrationDatabase.seed(db);
        MigrationDatabase.script(db, "db/migration/V007__batch_column_mapping.sql");
        properties.add("spring.datasource.url", () -> "jdbc:mysql://" + database.getHost() + ":" + database.getMappedPort(3306)
                + "/data_db?allowPublicKeyRetrieval=true&useSSL=false");
        properties.add("spring.datasource.password", () -> database.getEnvMap().get("MYSQL_PASSWORD"));
    }

    @AfterAll
    static void stopDatabase() {
        database.stop();
    }
}
