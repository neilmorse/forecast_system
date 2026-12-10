package com.yt.data.controller;

import com.yt.data.service.IndustryAnalysisService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
public class IndustryAnalysisController {
    private final IndustryAnalysisService analysis;

    public IndustryAnalysisController(IndustryAnalysisService analysis) {
        this.analysis = analysis;
    }

    @GetMapping("/api/scopes/{scopeId}/{view:industry-analysis|teaching-analysis}")
    public IndustryAnalysisService.Result query(@AuthenticationPrincipal Jwt jwt, @PathVariable long scopeId, @PathVariable String view,
            @RequestParam(required=false) String month, @RequestParam(required=false) String region,
            @RequestParam(required=false) String jobFamily, @RequestParam(required=false) String city,
            @RequestParam(required=false) String industry, @RequestParam int page, @RequestParam int size) {
        return analysis.query(jwt, ImportWriteController.requirePositive(scopeId), month, region, jobFamily, page, size, "teaching-analysis".equals(view),city,industry);
    }
}
