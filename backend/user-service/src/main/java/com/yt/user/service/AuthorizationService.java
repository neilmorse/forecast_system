package com.yt.user.service;

import com.yt.user.service.SessionService.SessionView;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

@Service
public class AuthorizationService {
    private final SessionService sessions;

    public AuthorizationService(SessionService sessions) {
        this.sessions = sessions;
    }

    // Implements: [REQ-01] [AC-25] the data analyst role and the requested data scope are both required.
    public void check(String accessToken, long scopeId) {
        SessionView current = sessions.currentSession(accessToken);
        if (!current.getRoles().contains("DATA_ANALYST")
                || current.getScopes().stream().noneMatch(scope -> scope.getId() == scopeId)) {
            throw new AccessDeniedException("Insufficient role or data scope");
        }
    }
}
