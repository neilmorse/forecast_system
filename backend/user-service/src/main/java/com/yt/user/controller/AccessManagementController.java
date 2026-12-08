package com.yt.user.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.yt.user.security.SessionSecurity;
import com.yt.user.service.AccessManagementService;
import org.springframework.web.bind.annotation.*;
import javax.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/scopes/{scope}/access")
public class AccessManagementController {
    private final AccessManagementService service;

    public AccessManagementController(AccessManagementService service) {
        this.service = service;
    }

    @GetMapping("/accounts")
    public List<AccessManagementService.Account> list(@PathVariable long scope, HttpServletRequest request) {
        return service.accounts(SessionSecurity.bearerToken(request),scope);
    }

    @PutMapping("/accounts/{target}")
    public AccessManagementService.Account replace(@PathVariable long scope, @PathVariable long target,
            @RequestBody AccessManagementService.Change change, HttpServletRequest request) throws JsonProcessingException {
        return service.replace(SessionSecurity.bearerToken(request),scope,target,change);
    }

    @GetMapping("/audit")
    public List<Map<String,Object>> audit(@PathVariable long scope,
            @RequestParam(defaultValue="9223372036854775807") long beforeId,HttpServletRequest request) {
        return service.audit(SessionSecurity.bearerToken(request),scope,beforeId);
    }
}
