package com.yt.user.controller;

import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.service.SessionService;
import org.mapstruct.Mapper;

import java.time.Instant;
import java.util.List;

// Implements: [REQ-01] [AC-25], plan §3 session DTOs with string identifiers.
@Mapper(componentModel = "spring")
public interface SessionDtoMapper {
    LoginResponse toLoginResponse(SessionService.LoginResponse response);

    SessionView toSessionView(SessionService.SessionView session);

    Scope toScope(AuthorizationScope scope);

    final class LoginResponse {
        public final String accessToken;
        public final String tokenType;
        public final Instant expiresAt;
        public final SessionView session;

        public LoginResponse(String accessToken, String tokenType, Instant expiresAt, SessionView session) {
            this.accessToken = accessToken;
            this.tokenType = tokenType;
            this.expiresAt = expiresAt;
            this.session = session;
        }
    }

    final class SessionView {
        public final String userId;
        public final List<String> roles;
        public final List<Scope> scopes;

        public SessionView(String userId, List<String> roles, List<Scope> scopes) {
            this.userId = userId;
            this.roles = roles;
            this.scopes = scopes;
        }
    }

    final class Scope {
        public final String id;
        public final String label;

        public Scope(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }
}
