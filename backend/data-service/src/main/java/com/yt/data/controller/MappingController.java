package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.controller.ImportDtoMapper.MappingView;
import com.yt.data.service.ColumnSelection;
import com.yt.data.service.MappingService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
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
public class MappingController {
    private final MappingService mappings;
    private final ImportDtoMapper dto;

    public MappingController(MappingService mappings, ImportDtoMapper dto) {
        this.mappings = mappings;
        this.dto = dto;
    }

    // Implements: [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27]
    @GetMapping("/api/scopes/{scopeId}/import-batches/{batchId}/mapping")
    public MappingView read(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId) {
        return dto.toMapping(mappings.read(jwt, requirePositive(scopeId), requirePositive(batchId)));
    }

    // Implements: [REQ-02] [AC-25] [AC-27] [AC-28]
    @PutMapping(path = "/api/scopes/{scopeId}/import-batches/{batchId}/mapping", consumes = MediaType.APPLICATION_JSON_VALUE)
    public MappingView save(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable long batchId,
                            @RequestBody JsonNode request) {
        requirePositive(scopeId);
        requirePositive(batchId);
        long revision = readRevisionValue(request.path("revision"));
        JsonNode columns = request.path("columns");
        if (request.size() != 2 || !columns.isArray()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        List<ColumnSelection> choices = new ArrayList<>();
        for (JsonNode column : columns) {
            JsonNode index = column.path("sourceIndex");
            JsonNode field = column.path("targetField");
            JsonNode basis = column.path("identityBasis");
            if (!column.isObject() || column.size() != (basis.isMissingNode() ? 2 : 3)
                    || !index.isIntegralNumber() || !index.canConvertToInt()
                    || !(field.isTextual() || field.isNull())
                    || !(basis.isMissingNode() || basis.isNull() || basis.isTextual())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            }
            choices.add(new ColumnSelection(index.intValue(), field.textValue(), basis.textValue()));
        }
        try {
            return dto.toMapping(mappings.save(jwt, scopeId, batchId, revision, choices));
        } catch (ColumnSelection.DuplicateTargetMapping duplicate) {
            throw new ApiExceptionHandler.MappingConflict(batchId, duplicate);
        }
    }
}
