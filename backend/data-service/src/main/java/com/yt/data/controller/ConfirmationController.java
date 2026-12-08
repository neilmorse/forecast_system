package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.controller.ImportDtoMapper.BatchView;
import com.yt.data.mapper.ImportBatchMapper.Batch;
import com.yt.data.service.ConfirmationService;
import com.yt.data.service.ConfirmationService.Confirmation;
import com.yt.data.service.ImportBatchVisibility;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static com.yt.data.controller.ImportWriteController.readRevisionValue;
import static com.yt.data.controller.ImportWriteController.requirePositive;

@RestController
public class ConfirmationController {
    private final ConfirmationService confirmations;
    private final ImportBatchVisibility visibility;
    private final ImportDtoMapper dto;

    public ConfirmationController(ConfirmationService confirmations, ImportBatchVisibility visibility, ImportDtoMapper dto) {
        this.confirmations = confirmations;
        this.visibility = visibility;
        this.dto = dto;
    }

    // Implements: [AC-21] [AC-22] [AC-25]. The client supplies only the row, field and basis.
    @PutMapping(path = "/api/scopes/{scopeId}/import-batches/{batchId}/confirmations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BatchView replace(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId,
                             @RequestBody JsonNode request) {
        requirePositive(scopeId);
        requirePositive(batchId);
        JsonNode items = request.path("confirmations");
        if (!request.isObject() || request.size() != 2 || !items.isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        long revision = readRevisionValue(request.path("revision"));
        List<Confirmation> requested = new ArrayList<>();
        for (JsonNode entry : items) {
            JsonNode row = entry.path("rowNumber");
            JsonNode field = entry.path("field");
            JsonNode basis = entry.path("basis");
            if (!entry.isObject() || entry.size() != 3 || !row.isIntegralNumber() || !row.canConvertToInt()
                    || row.intValue() < 2 || !field.isTextual() || !basis.isTextual()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            requested.add(new Confirmation(row.intValue(), field.textValue(), basis.textValue()));
        }
        Batch batch = confirmations.replace(jwt, scopeId, batchId, revision, requested);
        return visibility.find(scopeId, batch.id, jwt.getSubject()).map(projected -> dto.toBatch(projected.summary))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
