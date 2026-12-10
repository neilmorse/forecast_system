package com.yt.user.service;

import com.yt.user.mapper.UserAccessMapper;
import com.yt.user.mapper.UserAccessMapper.AuthorizationScope;
import com.yt.user.mapper.UserAccessMapper.UserAccess;
import com.yt.user.mapper.UserAccessMapper.UserAccount;
import com.yt.user.security.TokenService;
import com.yt.user.security.TokenService.IssuedToken;
import com.yt.user.security.TokenService.VerifiedToken;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class SessionService {
    private static final String ACTIVE = "ACTIVE";

    private final UserAccessMapper mapper;
    private final TokenService tokens;
    private final PasswordEncoder passwords = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    private final String unknownAccountHash = passwords.encode(UUID.randomUUID().toString());

    public SessionService(UserAccessMapper mapper, TokenService tokens) {
        this.mapper = mapper;
        this.tokens = tokens;
    }

    // Implements: [REQ-01] [AC-25] validate credentials and read the current role and scopes before issuance.
    public LoginResponse login(String username, String password) {
        if (username == null || password == null) {
            throw invalidCredentials();
        }
        Optional<UserAccount> account = mapper.findAccountByUsername(username);
        String hash = account.map(value -> Objects.requireNonNull(value.getPasswordHash(), "Missing account password hash"))
                .orElse(unknownAccountHash);
        if (!passwords.matches(password, hash) || !account.isPresent() || !ACTIVE.equals(account.get().getStatus())) {
            account.ifPresent(value -> mapper.recordLogin(value.getId(), "DENIED"));
            throw invalidCredentials();
        }
        long userId = account.get().getId();
        UserAccess current = mapper.findUserAccessBySubject(userId).filter(SessionService::hasCurrentAccess)
                .orElseThrow(SessionService::invalidCredentials);
        LoginResponse response = new LoginResponse(tokens.issue(userId), new SessionView(current));
        mapper.recordLogin(userId, "SUCCESS");
        return response;
    }

    // Implements: [REQ-01] [AC-25] query the current grants using the verified token's identity.
    public SessionView currentSession(String accessToken) {
        return new SessionView(currentAccess(tokens.verify(accessToken)));
    }

    // Implements: [REQ-01] [AC-25] revoke the current token until its original expiration time.
    public void logout(String accessToken) {
        VerifiedToken token = tokens.verify(accessToken);
        currentAccess(token);
        try {
            LocalDateTime expiresAtUtc = LocalDateTime.ofInstant(token.getExpiresAt(), ZoneOffset.UTC);
            if (mapper.insertRevokedToken(token.getUserId(), token.getTokenId(), expiresAtUtc) != 1) {
                throw invalidSession();
            }
        } catch (DuplicateKeyException ex) {
            // A concurrent logout already wrote the same token ID.
            throw invalidSession();
        }
    }

    private UserAccess currentAccess(VerifiedToken token) {
        return mapper.findUserAccessByToken(token.getUserId(), token.getTokenId())
                .filter(SessionService::hasCurrentAccess).orElseThrow(SessionService::invalidSession);
    }

    private static boolean hasCurrentAccess(UserAccess access) {
        return ACTIVE.equals(access.getStatus()) && !access.isTokenRevoked();
    }

    private static BadCredentialsException invalidCredentials() {
        return new BadCredentialsException("Invalid credentials");
    }

    private static BadCredentialsException invalidSession() {
        return new BadCredentialsException("Invalid session token");
    }

    public static final class LoginResponse {
        private final IssuedToken token;
        private final SessionView session;

        private LoginResponse(IssuedToken token, SessionView session) {
            this.token = token;
            this.session = session;
        }

        public String getAccessToken() { return token.getAccessToken(); }

        public String getTokenType() { return "Bearer"; }

        public Instant getExpiresAt() { return token.getExpiresAt(); }

        public SessionView getSession() { return session; }
    }

    public static final class SessionView {
        private final long userId;
        private final List<String> roles;
        private final List<AuthorizationScope> scopes;

        private SessionView(UserAccess access) {
            this.userId = access.getUserId();
            this.roles = Collections.unmodifiableList(new ArrayList<>(access.getRoles()));
            this.scopes = Collections.unmodifiableList(new ArrayList<>(access.getScopes()));
        }

        public long getUserId() { return userId; }

        public List<String> getRoles() { return roles; }

        public List<AuthorizationScope> getScopes() { return scopes; }
    }
}
