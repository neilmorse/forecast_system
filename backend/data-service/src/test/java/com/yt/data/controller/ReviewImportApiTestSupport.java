package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.parse.ImportCaseFiles;
import com.yt.data.parse.ImportCaseFiles.Format;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultMatcher;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

abstract class ReviewImportApiTestSupport extends ImportApiTestSupport {
    ObjectNode reviewFixture;

    @BeforeEach
    void allowsConfirmationBasisInTheSyntheticSource() throws Exception {
        reviewFixture = (ObjectNode) ImportCaseFiles.load();
        jdbc.update("UPDATE scope_source_policy SET retain_fields=JSON_ARRAY_APPEND(retain_fields,'$','confirmationBasis'), "
                + "display_fields=JSON_ARRAY_APPEND(display_fields,'$','confirmationBasis') WHERE scope_id=? AND source_id=201", scopeId);
    }

    MockMultipartFile uploadFile(String... names) throws Exception {
        ArrayNode rows = ((ObjectNode) reviewFixture.required("cases")).putObject("http-test").putObject("files").putArray("upload");
        for (String name : names) {
            rows.add(name);
        }
        return new MockMultipartFile("file", "review.csv", "text/csv",
                ImportCaseFiles.generate(reviewFixture, "http-test", Format.CSV).get("upload"));
    }

    JsonNode upload(MockMultipartFile file, ResultMatcher expected) throws Exception {
        return body(mvc.perform(multipart(batches()).file(file).with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(expected).andReturn());
    }

    JsonNode submit(String batch, String revision, ResultMatcher expected) throws Exception {
        return body(mvc.perform(post(batches() + "/" + batch + "/submit").with(jwt().jwt(token -> token.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(json.createObjectNode().put("revision", revision).toString()))
                .andExpect(expected).andReturn());
    }

    JsonNode replace(String batch, String request, ResultMatcher expected) throws Exception {
        return body(mvc.perform(put(batches() + "/" + batch + "/confirmations").with(jwt().jwt(token -> token.subject("10101")))
                .contentType(MediaType.APPLICATION_JSON).content(request)).andExpect(expected).andReturn());
    }

    JsonNode rows(String batch) throws Exception {
        return body(mvc.perform(get(batches() + "/" + batch + "/rows").param("page", "1").param("size", "20")
                .with(jwt().jwt(token -> token.subject("10101")))).andExpect(status().isOk()).andReturn()).required("items");
    }

    JsonNode batch(String batch) throws Exception {
        return body(mvc.perform(get(batches() + "/" + batch).with(jwt().jwt(token -> token.subject("10101"))))
                .andExpect(status().isOk()).andReturn());
    }

    String historicalPreview(String... rows) throws Exception {
        return Long.toString(historicalPreview(uploadFile(rows)));
    }

    String seed(String... rows) throws Exception {
        String batch = historicalPreview(rows);
        submit(batch, "1", status().isOk());
        return batch;
    }
}
