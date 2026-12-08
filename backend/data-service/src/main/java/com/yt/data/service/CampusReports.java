package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import static com.yt.data.security.AuthorizationClient.Action.*;

@Service
public class CampusReports {
    private static final String REPORTS = "SELECT CAST(id AS CHAR) id,CAST(publication_id AS CHAR) publicationId,title,body,"
            + "CAST(author_id AS CHAR) authorId,CAST(reviewer_id AS CHAR) reviewerId,status,CAST(version AS CHAR) version,reason,"
            + "DATE_FORMAT(published_at,'%Y-%m-%dT%H:%i:%s.%fZ') publishedAt FROM campus_report WHERE scope_id=?";
    private final AuthorizationClient auth;
    private final PublicationQueryService publications;
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public CampusReports(AuthorizationClient auth, PublicationQueryService publications, JdbcTemplate db, ObjectMapper json) {
        this.auth=auth;
        this.publications=publications;
        this.db=db;
        this.json=json;
    }
    private boolean permitted(Jwt jwt,long scope,AuthorizationClient.Action action) {
        try { auth.check(jwt,Long.toString(scope),action); return true; }
        catch (ResponseStatusException e) {
            if(e.getStatus()!=HttpStatus.FORBIDDEN) throw e;
            return false;
        }
    }
    public List<Map<String,Object>> list(Jwt jwt,long scope) {
        auth.check(jwt,Long.toString(scope),CAMPUS_READ);
        boolean review=permitted(jwt,scope,LEAD_REVIEW);
        boolean author=permitted(jwt,scope,QUERY_RESULT);
        return db.queryForList(REPORTS+" AND (status='PUBLISHED' OR (? AND author_id=?) OR (? AND status IN ('PENDING','RETURNED'))) ORDER BY campus_report.id DESC",
                scope,author,jwt.getSubject(),review);
    }
    public List<Map<String,Object>> published(Jwt jwt,long scope) {
        auth.check(jwt,Long.toString(scope),CAMPUS_READ);
        return db.queryForList(REPORTS+" AND status='PUBLISHED' ORDER BY published_at DESC,id DESC",scope);
    }
    public Map<String,Object> download(Jwt jwt,long scope,long id) {
        auth.check(jwt,Long.toString(scope),CAMPUS_READ);
        return one(REPORTS+" AND id=? AND status='PUBLISHED'",scope,id);
    }
    @Transactional
    public Map<String,Object> create(Jwt jwt,long scope,JsonNode body) {
        long evidenceId=body.path("publicationId").asLong();
        publications.detail(jwt,scope,evidenceId);
        db.update("INSERT INTO campus_report(scope_id,publication_id,title,body,author_id,status,version) VALUES (?,?,?,?,?,'DRAFT',1)",
                scope,evidenceId,text(body,"title",191),text(body,"body",12000),jwt.getSubject());
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        return receipt(scope,id,jwt,"CREATE");
    }
    @Transactional
    public Map<String,Object> update(Jwt jwt,long scope,long id,JsonNode input) {
        String action=input.path("action").asText();
        boolean review=action.equals("PUBLISH") || action.equals("RETURN");
        if(!review && !action.equals("SAVE") && !action.equals("SUBMIT")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        auth.check(jwt,Long.toString(scope),review?LEAD_REVIEW:QUERY_RESULT);
        Map<String,Object> old=one(REPORTS+" AND id=? FOR UPDATE",scope,id);
        if(!review && !jwt.getSubject().equals(old.get("authorId"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(!input.path("version").asText().equals(old.get("version"))) throw conflict();
        if(review) {
            if(!"PENDING".equals(old.get("status"))) throw conflict();
            boolean publish=action.equals("PUBLISH");
            db.update("UPDATE campus_report SET status=?,reviewer_id=?,reason=?,version=version+1,published_at=IF(?,UTC_TIMESTAMP(6),NULL) WHERE scope_id=? AND id=?",
                    publish?"PUBLISHED":"RETURNED",jwt.getSubject(),text(input,"reason",4000),publish,scope,id);
        } else {
            if(!"DRAFT".equals(old.get("status")) && !"RETURNED".equals(old.get("status"))) throw conflict();
            db.update("UPDATE campus_report SET title=?,body=?,status=?,version=version+1 WHERE scope_id=? AND id=?",
                    input.has("title")?text(input,"title",191):old.get("title"),input.has("body")?text(input,"body",12000):old.get("body"),
                    action.equals("SUBMIT")?"PENDING":"DRAFT",scope,id);
        }
        return receipt(scope,id,jwt,action);
    }
    private Map<String,Object> receipt(long scope,long id,Jwt jwt,String action) {
        Map<String,Object> row=one(REPORTS+" AND id=?",scope,id);
        db.update("INSERT INTO business_audit(scope_id,actor_id,action,entity_id,version,occurred_at,detail) VALUES (?,?,?,?,?,UTC_TIMESTAMP(6),?)",
                scope,jwt.getSubject(),"REPORT_"+action,id,row.get("version"),json.valueToTree(row).toString());
        return row;
    }
    private Map<String,Object> one(String sql,long scope,long id) {
        List<Map<String,Object>> rows=db.queryForList(sql,scope,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    private static String text(JsonNode body,String key,int limit) {
        String value=body.path(key).textValue();
        if(value==null || value.trim().isEmpty() || value.length()>limit) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return value.trim();
    }
    private static ResponseStatusException conflict() {return new ResponseStatusException(HttpStatus.CONFLICT,"报告版本或状态已改变");}
}
