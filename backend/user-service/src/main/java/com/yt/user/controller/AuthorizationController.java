package com.yt.user.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.user.security.SessionSecurity;
import com.yt.user.service.AuthorizationService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Arrays;

@RestController
public class AuthorizationController {
    private final AuthorizationService authorizations;

    public AuthorizationController(AuthorizationService authorizations) {
        this.authorizations = authorizations;
    }

    // Implements: [REQ-01] [AC-25], plan §3 check the original JWT for the requested scope and operation.
    @PostMapping("/internal/authorizations/check")
    public ResponseEntity<Void> check(@RequestBody JsonNode request, HttpServletRequest servletRequest) {
        String scope = request.path("scopeId").textValue();
        String action = request.path("action").textValue();
        long scopeId;
        try {
            scopeId = Long.parseLong(scope);
        } catch (NumberFormatException ex) {
            return invalidRequest();
        }
        if (scopeId <= 0 || !Long.toString(scopeId).equals(scope)
                || Arrays.stream(Action.values()).noneMatch(operation -> operation.name().equals(action))) {
            return invalidRequest();
        }
        authorizations.check(SessionSecurity.bearerToken(servletRequest), scopeId, action);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Void> invalidRequest() {
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler({BadCredentialsException.class, OAuth2AuthenticationException.class})
    public ResponseEntity<Void> invalidAuthentication() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Void> insufficientAuthorization() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    // Implements: [REQ-01] [REQ-02] [AC-25] [AC-27]
    private enum Action {
        UPLOAD, PREVIEW, CONFIRM, SUBMIT, QUERY_RESULT, TEACHING_ANALYSIS, LEAD_REVIEW, TEACHER_EDIT, CAMPUS_READ, MANAGE_POLICY, READ_AUDIT, CONFIGURE_MODEL, DOWNLOAD_TEMPLATE, READ_MAPPING, SAVE_MAPPING
    }
}
