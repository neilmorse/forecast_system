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
    public void check(String accessToken, long scopeId, String action) {
        SessionView current = sessions.currentSession(accessToken);
        boolean roleAllowed;
        switch (action) {
            case "MANAGE_POLICY":
            case "CONFIGURE_MODEL":
                roleAllowed = current.getRoles().contains("SYSTEM_ADMIN");
                break;
            case "READ_AUDIT":
                roleAllowed = current.getRoles().contains("SYSTEM_ADMIN") || current.getRoles().contains("AUDITOR");
                break;
            case "LEAD_REVIEW":
                roleAllowed = current.getRoles().contains("PROGRAM_LEAD");
                break;
            case "TEACHER_EDIT":
                roleAllowed = current.getRoles().contains("TEACHER");
                break;
            case "CAMPUS_READ":
                roleAllowed = !current.getRoles().isEmpty();
                break;
            case "TEACHING_ANALYSIS":
                roleAllowed = current.getRoles().contains("TEACHER") || current.getRoles().contains("PROGRAM_LEAD");
                break;
            default:
                roleAllowed = current.getRoles().contains("DATA_ANALYST");
        }
        if (!roleAllowed
                || current.getScopes().stream().noneMatch(scope -> scope.getId() == scopeId)) {
            throw new AccessDeniedException("Insufficient role or data scope");
        }
    }
}
