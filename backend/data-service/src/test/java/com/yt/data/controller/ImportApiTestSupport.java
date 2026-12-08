package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.DataApplication;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.service.ImportPreviewService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = DataApplication.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@ActiveProfiles("test")
abstract class ImportHttpTestSupport {
    @Autowired MockMvc mvc;
    @Autowired ImportPreviewService previews;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @MockBean AuthorizationClient authorization;
    @MockBean JwtDecoder jwtDecoder;

    long scopeId;

    @BeforeEach
    void createsAnIsolatedScope() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("data_db");
        assertThat(jdbc.queryForObject("SELECT VERSION()", String.class)).startsWith("8.4.");
        scopeId = ThreadLocalRandom.current().nextLong(9_007_199_254_740_992L, Long.MAX_VALUE);
        jdbc.update("INSERT INTO scope_control (scope_id) VALUES (?)", scopeId);
        assertThat(jdbc.update("INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) "
                + "SELECT ?, source_id, can_acquire, retain_fields, display_fields FROM scope_source_policy WHERE scope_id=101",
                scopeId)).isEqualTo(3);
    }

    @AfterEach
    void deletesOnlyTheTestScope() {
        if (scopeId != 0) {
            for (String table : new String[] {"successful_import", "import_column_mapping", "import_field_change", "publication_field_source",
                    "publication_identifier", "publication_source", "import_row", "import_batch",
                    "recruitment_publication", "scope_source_policy", "scope_control"}) {
                jdbc.update("DELETE FROM " + table + " WHERE scope_id=?", scopeId);
            }
        }
    }

    // Historical preview fixtures for submission and row-query contracts.
    long historicalPreview(MockMultipartFile file) throws IOException {
        Jwt actor = Jwt
                .withTokenValue("synthetic").header("alg", "RS256").subject("10101").build();
        try (InputStream input = file.getInputStream()) {
            return previews.preview(actor, scopeId, file.getOriginalFilename(), input).batch.id;
        }
    }

    String batches() {
        return path(scopeId);
    }

    static String path(long scope) {
        return "/api/scopes/" + scope + "/import-batches";
    }

    JsonNode contract(String name) throws IOException {
        return json.readTree(Paths.get("..", "..", "tests", "fixtures", "contracts", name).toFile());
    }

    JsonNode body(MvcResult result) throws IOException {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    static MockMultipartFile fixture(String name) throws IOException {
        return new MockMultipartFile("file", name, "application/octet-stream",
                Files.readAllBytes(Paths.get("..", "..", "tests", "fixtures", "imports", name)));
    }
}

@EnabledIfEnvironmentVariable(named = "DATA_DB_TEST_URL", matches = ".+")
abstract class ImportApiTestSupport extends ImportHttpTestSupport {
}
