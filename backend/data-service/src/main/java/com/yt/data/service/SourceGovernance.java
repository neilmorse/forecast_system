package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;
import static com.yt.data.security.AuthorizationClient.Action.*;

@Service
public class SourceGovernance {
    private static final Set<String> FIELDS = new HashSet<>(Arrays.asList("jobTitle","region","publishedOn","headcount","descriptionExcerpt","skillRequirements"));
    private final AuthorizationClient auth;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public SourceGovernance(AuthorizationClient auth, JdbcTemplate db, ObjectMapper json) {
        this.auth = auth;
        this.db = db;
        this.json = json;
    }

    public List<Map<String,Object>> list(Jwt jwt, long scope) {
        auth.check(jwt, Long.toString(scope), MANAGE_POLICY);
        return db.query("SELECT p.source_id,s.name,p.policy_version,p.display_fields,p.teaching_fields,p.model_fields,p.lead_verify_original FROM scope_source_policy p "
                + "JOIN source_channel s ON s.id=p.source_id WHERE scope_id=? ORDER BY p.source_id", (row,n) -> {
            Map<String,Object> item = new LinkedHashMap<>();
            item.put("id",row.getString(1));
            item.put("name",row.getString(2));
            item.put("version",row.getString(3));
            try {
                Set<String> available = new TreeSet<>(Arrays.asList(json.readValue(row.getString(4),String[].class)));
                item.put("originalAvailable",available.contains("originalUrl"));
                item.put("leadVerifyOriginal",row.getBoolean(7));
                available.retainAll(FIELDS);
                item.put("availableFields",available);
                item.put("teachingFields",json.readTree(row.getString(5)));
                item.put("modelFields",json.readTree(row.getString(6)));
            } catch (JsonProcessingException malformed) { throw new IllegalStateException("来源用途配置无效",malformed); }
            return item;
        },scope);
    }

    @Transactional
    public void replace(Jwt jwt, long scope, long source, Change change) throws JsonProcessingException {
        auth.check(jwt, Long.toString(scope), MANAGE_POLICY);
        List<Map<String,Object>> rows = db.queryForList("SELECT policy_version,display_fields FROM scope_source_policy WHERE scope_id=? AND source_id=? FOR UPDATE",scope,source);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (change.version == null || !change.version.matches("[1-9][0-9]*") || change.teachingFields == null || change.modelFields == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Set<String> allowed = new HashSet<>(Arrays.asList(json.readValue(rows.get(0).get("display_fields").toString(),String[].class)));
        if (Boolean.TRUE.equals(change.leadVerifyOriginal) && !allowed.contains("originalUrl")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"原始链接未获展示授权");
        allowed.retainAll(FIELDS);
        if (!allowed.containsAll(change.teachingFields) || !allowed.containsAll(change.modelFields))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "字段超出获准展示范围");
        if (!rows.get(0).get("policy_version").toString().equals(change.version)) throw new ResponseStatusException(HttpStatus.CONFLICT);
        db.update("UPDATE scope_source_policy SET teaching_fields=?,model_fields=?,lead_verify_original=COALESCE(?,lead_verify_original),policy_version=policy_version+1 WHERE scope_id=? AND source_id=?",
                json.writeValueAsString(change.teachingFields),json.writeValueAsString(change.modelFields),change.leadVerifyOriginal,scope,source);
        db.update("INSERT INTO business_audit(scope_id,actor_id,action,entity_id,version,occurred_at,detail) VALUES (?,?,'SOURCE_POLICY',?,?,UTC_TIMESTAMP(6),?)",
                scope,jwt.getSubject(),source,Long.parseLong(change.version)+1,json.writeValueAsString(change));
    }

    public List<Map<String,Object>> audit(Jwt jwt,long scope,long before) {
        auth.check(jwt,Long.toString(scope),READ_AUDIT);
        return db.queryForList("SELECT CAST(id AS CHAR) id,CAST(actor_id AS CHAR) actorId,action,CAST(entity_id AS CHAR) entityId,CAST(version AS CHAR) version,"
                + "DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ') occurredAt FROM business_audit WHERE scope_id=? AND id<? ORDER BY business_audit.id DESC LIMIT 100",scope,before);
    }

    public static final class Change {
        public String version;
        public Boolean leadVerifyOriginal;
        public Set<String> teachingFields, modelFields;
    }
}
