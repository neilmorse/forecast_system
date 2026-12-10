package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.service.ModelAnalysisService;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/scopes/{scope}")
public class ModelAnalysisController {
    private final ModelAnalysisService service;
    public ModelAnalysisController(ModelAnalysisService service) { this.service=service; }
    @GetMapping("/model-audit")
    public JsonNode audit(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,
                          @RequestParam(defaultValue="9223372036854775807") long beforeId) { return service.audit(jwt,scope,beforeId); }
    @GetMapping("/model-connections")
    public JsonNode connections(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) { return service.manage(jwt,scope,"model-connections",HttpMethod.GET,null); }
    @PostMapping("/model-connections")
    public JsonNode add(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.manage(jwt,scope,"model-connections",HttpMethod.POST,body); }
    @PutMapping("/model-connections/{id}")
    public JsonNode update(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id,@RequestBody JsonNode body) { return service.manage(jwt,scope,"model-connections/"+id,HttpMethod.PUT,body); }
    @PutMapping("/model-routing")
    public JsonNode routing(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.manage(jwt,scope,"model-routing",HttpMethod.PUT,body); }
    @GetMapping("/model-config")
    public JsonNode config(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) { return service.config(jwt,scope,HttpMethod.GET,null); }
    @PutMapping("/model-config")
    public JsonNode configure(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.config(jwt,scope,HttpMethod.PUT,body); }
    @PostMapping("/analysis-tasks")
    public JsonNode run(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.run(jwt,scope,body); }
    @GetMapping(value="/analysis-tasks", params="requestId")
    public JsonNode batchResult(@AuthenticationPrincipal Jwt jwt, @PathVariable long scope,
                                @RequestParam java.util.UUID requestId) {
        return service.batchResult(jwt, scope, requestId);
    }
    @GetMapping("/analysis-tasks")
    public JsonNode history(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestParam(required=false) Long publicationId,
                            @RequestParam(defaultValue="9223372036854775807") long beforeId) {
        return service.history(jwt,scope,publicationId,beforeId);
    }
}
