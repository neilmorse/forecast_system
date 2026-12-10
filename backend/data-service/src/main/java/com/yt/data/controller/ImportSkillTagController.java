package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.security.BusinessServiceClient;
import com.yt.data.service.ImportPreviewService;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;

@RestController
@RequestMapping("/api/scopes/{scope}/import-batches/{id}/skill-tags")
public class ImportSkillTagController {
    private final ImportPreviewService previews;
    private final BusinessServiceClient client;
    private final ObjectMapper json;

    public ImportSkillTagController(ImportPreviewService previews, BusinessServiceClient client, ObjectMapper json) {
        this.previews = previews;
        this.client = client;
        this.json = json;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ObjectNode> match(@AuthenticationPrincipal Jwt jwt, @PathVariable long scope, @PathVariable long id,
            @RequestParam long revision, @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String snapshot, @RequestPart MultipartFile file) throws IOException {
        String name = file.getOriginalFilename();
        if (name == null || file.isEmpty() || offset < 0 || revision < 1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        List<String> texts;
        try (InputStream input = file.getInputStream()) {
            texts = previews.tagTexts(jwt, scope, id, revision, name, input);
        }
        String digest = fingerprint(texts);
        if (offset > texts.size() || offset > 0 && !digest.equals(snapshot))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "获准的技能文本已变化，请重新匹配");
        int end = offset;
        int length = 0;
        while (end < texts.size() && end - offset < 12) {
            int size = texts.get(end).length();
            if (end > offset && length + size > 2000) break;
            length += size;
            end++;
        }
        ObjectNode result = json.createObjectNode().put("hasEvidence", !texts.isEmpty()).put("snapshot", digest);
        result.putNull("next");
        if (end < texts.size()) result.put("next", end);
        result.putArray("tags");
        if (end > offset) {
            JsonNode tags = client.exchange("ai-service", "/internal/scopes/" + scope + "/import-skill-tags",
                    HttpMethod.POST, texts.subList(offset, end));
            if (tags == null || !tags.isArray()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "模型标签响应无效");
            try (InputStream input = file.getInputStream()) {
                if (!texts.equals(previews.tagTexts(jwt, scope, id, revision, name, input)))
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "获准的技能文本已变化，请重新匹配");
            }
            result.set("tags", tags);
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    private String fingerprint(List<String> texts) throws IOException {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(texts)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
