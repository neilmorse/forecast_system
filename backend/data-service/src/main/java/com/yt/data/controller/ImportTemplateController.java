package com.yt.data.controller;

import com.yt.data.parse.ImportTemplate;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static com.yt.data.controller.ImportWriteController.requirePositive;
import static com.yt.data.security.AuthorizationClient.Action.DOWNLOAD_TEMPLATE;

@RestController
public class ImportTemplateController {
    private static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);
    private final AuthorizationClient authorization;

    public ImportTemplateController(AuthorizationClient authorization) {
        this.authorization = authorization;
    }

    // Implements: [REQ-01] [REQ-02] [AC-02] [AC-25] [AC-27]
    @GetMapping("/api/scopes/{scopeId}/import-template")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId,
                                           @RequestParam(required = false) String format) throws IOException {
        authorization.check(jwt, Long.toString(requirePositive(scopeId)), DOWNLOAD_TEMPLATE);
        String extension = format == null ? "xlsx" : format;
        MediaType type;
        byte[] file;
        switch (extension) {
            case "xlsx":
                type = XLSX;
                file = ImportTemplate.xlsxTemplate();
                break;
            case "csv":
                type = CSV;
                file = ImportTemplate.csvTemplate();
                break;
            default:
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        ContentDisposition attachment = ContentDisposition.attachment().filename("import-template." + extension).build();
        return ResponseEntity.ok().contentType(type).header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString()).body(file);
    }
}
