package com.yt.data.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.ImportBatchMapper;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.mapper.ImportDatabaseTestConfiguration;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.parse.CsvImportParser;
import com.yt.data.parse.ExcelImportParser;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import com.yt.data.parse.UploadLimits;
import com.yt.data.security.AuthorizationClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = {ImportDatabaseTestConfiguration.class, ReviewServiceTestSupport.JsonTestConfiguration.class,
        ImportPreviewService.class, ImportSubmitService.class, ReviewPreview.class, ImportBatchVisibility.class,
        PublicationQueryService.class, SuccessfulImports.class, ConfirmationService.class, SourcePolicy.class, ImportRowValidator.class,
        CsvImportParser.class, ExcelImportParser.class, UploadLimits.class},
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
abstract class ReviewServiceTestSupport {
    static final Instant CONFIRMED_AT = Instant.parse("2026-11-26T02:00:00Z");
    @Autowired JdbcTemplate jdbc;
    @Autowired ImportBatchMapper batches;
    @Autowired PublicationMapper publications;
    @Autowired ImportPreviewService previews;
    @Autowired ImportSubmitService submissions;
    @MockBean AuthorizationClient authorization;

    final Jwt jwt = Jwt.withTokenValue("synthetic").header("alg", "RS256").subject("10101").build();
    private final List<Long> scopes = new ArrayList<>();
    long scope;
    ObjectNode fixture;

    @BeforeEach
    void preparesTestScope() throws IOException {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        scope = newScope();
        fixture = (ObjectNode) ImportCaseFiles.load();
    }

    long newScope() {
        long id = ThreadLocalRandom.current().nextLong(10_000, Long.MAX_VALUE);
        jdbc.update("INSERT INTO scope_control (scope_id) VALUES (?)", id);
        scopes.add(id);
        assertThat(jdbc.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), "
                + "JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') FROM scope_source_policy "
                + "WHERE (scope_id=101 AND source_id=201) OR (scope_id=102 AND source_id=202)", id)).isEqualTo(2);
        return id;
    }

    @AfterEach
    void deletesTestScopes() {
        for (long id : scopes) {
            if (tableExists("successful_import")) {
                jdbc.update("DELETE FROM successful_import WHERE scope_id=?", id);
            }
            for (String table : new String[]{"import_field_change", "publication_field_source", "publication_identifier",
                    "publication_source", "import_row", "import_batch", "recruitment_publication", "scope_source_policy", "scope_control"}) {
                jdbc.update("DELETE FROM " + table + " WHERE scope_id=?", id);
            }
        }
    }

    boolean tableExists(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM information_schema.tables "
                + "WHERE table_schema=DATABASE() AND table_name=?)", Boolean.class, name));
    }

    int count(String table, long scopeId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE scope_id=?", Integer.class, scopeId);
    }

    byte[] file(String scenario, String name, Format format) throws IOException {
        return ImportCaseFiles.generate(fixture, scenario, format).get(name);
    }

    byte[] fileOf(Format format, String... rows) throws IOException {
        com.fasterxml.jackson.databind.node.ArrayNode file = ((ObjectNode) fixture.required("cases")).putObject("test")
                .putObject("files").putArray("upload");
        for (String row : rows) {
            file.add(row);
        }
        return file("test", "upload", format);
    }

    Batch preview(long scopeId, byte[] bytes, Format format) throws IOException {
        return previews.preview(jwt, scopeId, "review." + format.name().toLowerCase(Locale.ROOT), new ByteArrayInputStream(bytes)).batch;
    }

    Batch commit(Batch preview) {
        return submissions.submit(jwt, preview.scopeId, preview.id, preview.revision).batch;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class JsonTestConfiguration {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(CONFIRMED_AT, ZoneOffset.UTC);
        }
    }
}
