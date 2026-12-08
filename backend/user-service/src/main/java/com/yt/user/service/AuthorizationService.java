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
    public void check(String accessToken, long scopeId, boolean teaching) {
        SessionView current = sessions.currentSession(accessToken);
        boolean roleAllowed = teaching ? current.getRoles().contains("TEACHER") || current.getRoles().contains("PROGRAM_LEAD")
                : current.getRoles().contains("DATA_ANALYST");
        if (!roleAllowed
                || current.getScopes().stream().noneMatch(scope -> scope.getId() == scopeId)) {
            throw new AccessDeniedException("Insufficient role or data scope");
        }
    }
}
