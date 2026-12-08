package com.yt.user.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class AccessManagementService {
    private static final Set<String> ROLES = new HashSet<>(Arrays.asList("TEACHER","PROGRAM_LEAD","AUDITOR","DATA_ANALYST","SYSTEM_ADMIN"));
    private final SessionService sessions;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AccessManagementService(SessionService sessions, JdbcTemplate jdbc, ObjectMapper json) {
        this.sessions = sessions;
        this.jdbc = jdbc;
        this.json = json;
    }

    private Set<String> authorize(SessionService.SessionView actor, long scope, boolean audit) {
        Set<String> scopes = actor.getScopes().stream().map(item -> Long.toString(item.getId())).collect(Collectors.toSet());
        if (!scopes.contains(Long.toString(scope)) || !(actor.getRoles().contains("SYSTEM_ADMIN")
                || audit && actor.getRoles().contains("AUDITOR"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return scopes;
    }

    @Transactional(readOnly = true)
    public List<Account> accounts(String token, long scope) {
        Set<String> managed = authorize(sessions.currentSession(token), scope, false);
        List<Long> ids = jdbc.queryForList("SELECT user_id FROM scope_grant WHERE scope_id=? ORDER BY user_id", Long.class, scope);
        return ids.stream().map(this::read).filter(account -> managed.containsAll(account.scopeIds)).collect(Collectors.toList());
    }

    private Account read(long id) {
        Account account = jdbc.queryForObject("SELECT username,access_version FROM user_account WHERE id=?",
                (row,n) -> new Account(Long.toString(id), row.getString(1), row.getString(2)), id);
        account.roles = jdbc.queryForList("SELECT role_code FROM user_role WHERE user_id=? ORDER BY role_code", String.class, id);
        account.scopeIds = jdbc.queryForList("SELECT scope_id FROM scope_grant WHERE user_id=? ORDER BY scope_id", String.class, id);
        return account;
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public Account replace(String token, long scope, long target, Change change) throws JsonProcessingException {
        SessionService.SessionView actor = sessions.currentSession(token);
        authorize(actor, scope, false);
        List<Long> locked = jdbc.queryForList("SELECT id FROM user_account WHERE id IN (?,?) ORDER BY id FOR UPDATE",
                Long.class, actor.getUserId(), target);
        if (!locked.contains(target)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        Set<String> managed = authorize(sessions.currentSession(token), scope, false);
        Account before = read(target);
        if (!before.scopeIds.contains(Long.toString(scope)) || !managed.containsAll(before.scopeIds))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (change == null || change.version == null || !change.version.matches("[1-9][0-9]*")
                || change.roles == null || !ROLES.containsAll(change.roles) || change.scopeIds == null
                || change.scopeIds.stream().anyMatch(id -> id == null || !id.matches("[1-9][0-9]*")))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (!managed.containsAll(change.scopeIds)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!before.version.equals(change.version)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("DELETE FROM user_role WHERE user_id=?", target);
        for (String role : change.roles) jdbc.update("INSERT INTO user_role VALUES (?,?)", target, role);
        jdbc.update("DELETE FROM scope_grant WHERE user_id=?", target);
        for (String id : change.scopeIds) jdbc.update("INSERT INTO scope_grant VALUES (?,?)", target, id);
        jdbc.update("UPDATE user_account SET access_version=access_version+1 WHERE id=?", target);
        Account after = read(target);
        jdbc.update("INSERT INTO access_audit(scope_id,actor_id,target_id,version,occurred_at,previous_grant,effective_grant) "
                        + "VALUES (?,?,?,?,UTC_TIMESTAMP(6),?,?)", scope, actor.getUserId(), target, after.version,
                json.writeValueAsString(before), json.writeValueAsString(after));
        return after;
    }

    public List<Map<String,Object>> audit(String token, long scope, long beforeId) {
        authorize(sessions.currentSession(token), scope, true);
        return jdbc.queryForList("SELECT CAST(id AS CHAR) id,CAST(actor_id AS CHAR) actorId,CAST(target_id AS CHAR) targetId,"
                + "CAST(version AS CHAR) version,DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ') occurredAt "
                + "FROM access_audit WHERE scope_id=? AND id<? ORDER BY id DESC LIMIT 100", scope, beforeId);
    }

    public static final class Change {
        public String version;
        public Set<String> roles;
        public Set<String> scopeIds;
    }
    public static final class Account {
        public final String id, username, version;
        public List<String> roles, scopeIds;
        Account(String id, String username, String version) {
            this.id=id;
            this.username=username;
            this.version=version;
        }
    }
}
