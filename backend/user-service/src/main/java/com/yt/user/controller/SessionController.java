package com.yt.user.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.user.security.SessionSecurity;
import com.yt.user.service.SessionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/session")
public class SessionController {
    private final SessionService sessions;
    private final SessionDtoMapper dto;

    public SessionController(SessionService sessions, SessionDtoMapper dto) {
        this.sessions = sessions;
        this.dto = dto;
    }

    // Implements: [REQ-01] [AC-25], plan §3 login and shared session representation.
    @PostMapping
    public ResponseEntity<?> login(@RequestBody JsonNode loginRequest) {
        JsonNode username = loginRequest.path("username");
        JsonNode password = loginRequest.path("password");
        if (!username.isTextual() || !password.isTextual()) {
            return invalidRequest();
        }
        return ResponseEntity.ok(dto.toLoginResponse(sessions.login(username.textValue(), password.textValue())));
    }

    // Implements: [REQ-01] [AC-25], plan §3 current authorization and revocation.
    @GetMapping
    public SessionDtoMapper.SessionView currentSession(HttpServletRequest request) {
        return dto.toSessionView(sessions.currentSession(SessionSecurity.bearerToken(request)));
    }

    @DeleteMapping
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        sessions.logout(SessionSecurity.bearerToken(request));
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> invalidRequest() {
        return error(HttpStatus.BAD_REQUEST, "Invalid login request");
    }

    @ExceptionHandler({BadCredentialsException.class, OAuth2AuthenticationException.class})
    public ResponseEntity<Map<String, Object>> invalidAuthentication() {
        return error(HttpStatus.UNAUTHORIZED, "Invalid authentication");
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", status.name());
        body.put("message", message);
        body.put("requestId", UUID.randomUUID().toString());
        body.put("issues", Collections.emptyList());
        return ResponseEntity.status(status).body(body);
    }
}
