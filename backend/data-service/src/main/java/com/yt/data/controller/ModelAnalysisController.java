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
    @GetMapping("/model-config")
    public JsonNode config(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) { return service.config(jwt,scope,HttpMethod.GET,null); }
    @PutMapping("/model-config")
    public JsonNode configure(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.config(jwt,scope,HttpMethod.PUT,body); }
    @PostMapping("/analysis-tasks")
    public JsonNode run(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) { return service.run(jwt,scope,body); }
    @GetMapping("/analysis-tasks")
    public JsonNode history(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) { return service.history(jwt,scope); }
}
