package com.yt.data.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.yt.data.service.SourceGovernance;
import com.yt.data.service.ClassificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/scopes/{scope}")
public class SourceGovernanceController {
    private final SourceGovernance governance;
    private final ClassificationService classifications;

    public SourceGovernanceController(SourceGovernance governance, ClassificationService classifications) {
        this.governance=governance;
        this.classifications=classifications;
    }

    @GetMapping("/recruitment-publications/{id}/classification")
    public ClassificationService.Review review(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id) {
        return classifications.read(jwt,scope,id);
    }
    @PutMapping("/recruitment-publications/{id}/classification")
    public ClassificationService.Review classify(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id,
                    @RequestBody ClassificationService.Review review) throws JsonProcessingException {
        return classifications.save(jwt,scope,id,review);
    }

    @GetMapping("/source-policies")
    public List<Map<String,Object>> policies(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) {
        return governance.list(jwt,scope);
    }
    @PutMapping("/source-policies/{source}")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void replace(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long source,
                        @RequestBody SourceGovernance.Change change) throws JsonProcessingException {
        governance.replace(jwt,scope,source,change);
    }
    @GetMapping("/business-audit")
    public List<Map<String,Object>> audit(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,
                                         @RequestParam(defaultValue="9223372036854775807") long beforeId) {
        return governance.audit(jwt,scope,beforeId);
    }
}
