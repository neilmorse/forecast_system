package com.yt.data.mapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public final class ImportDatabaseSnapshot {
    private ImportDatabaseSnapshot() {
    }

    public static JdbcTemplate userDatabase() {
        JdbcTemplate users = new JdbcTemplate(new DriverManagerDataSource(System.getenv("USER_DB_TEST_URL"),
                "user_service", System.getenv("USER_DB_TEST_PASSWORD")));
        assertThat(users.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("user_db");
        assertThat(users.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        return users;
    }

    public static Map<String, List<Map<String, Object>>> capture(JdbcTemplate data, long scope) {
        Map<String, List<Map<String, Object>>> snapshot = new LinkedHashMap<>();
        snapshot.put("recruitment_publication", select(data, scope, "recruitment_publication", "id"));
        snapshot.put("publication_source", select(data, scope, "publication_source", "id"));
        snapshot.put("publication_identifier", select(data, scope, "publication_identifier", "kind, identifier_digest"));
        snapshot.put("publication_field_source", select(data, scope, "publication_field_source", "publication_id, field_code"));
        snapshot.put("import_field_change", select(data, scope, "import_field_change", "batch_id, `row_number`, field_code"));
        snapshot.put("import_column_mapping", select(data, scope, "import_column_mapping", "batch_id, source_index"));
        snapshot.put("import_row", select(data, scope, "import_row", "batch_id, `row_number`"));
        snapshot.put("successful_import", select(data, scope, "successful_import", "file_digest"));
        snapshot.put("import_batch", select(data, scope, "import_batch", "id"));
        return snapshot;
    }

    private static List<Map<String, Object>> select(JdbcTemplate data, long scope, String table, String order) {
        return data.queryForList("SELECT * FROM " + table + " WHERE scope_id=? ORDER BY " + order, scope);
    }
}
