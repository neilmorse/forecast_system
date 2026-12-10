package com.yt.data.controller;
import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.service.ScheduledSources;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/scopes/{scope}/scheduled-sources")
public class ScheduledSourceController {
    private final ScheduledSources service;
    public ScheduledSourceController(ScheduledSources service){this.service=service;}
    @GetMapping public List<Map<String,Object>> list(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope){return service.list(jwt,scope);}
    @GetMapping("/{source}/history") public List<Map<String,Object>> history(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long source,
            @RequestParam(defaultValue="9223372036854775807") long beforeId){return service.history(jwt,scope,source,beforeId);}
    @PutMapping("/{source}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void configure(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long source,@RequestBody JsonNode body){service.configure(jwt,scope,source,body);}
    @PostMapping("/{source}/runs") public Map<String,Object> run(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long source,@RequestBody JsonNode body){return service.run(jwt,scope,source,body);}
}
