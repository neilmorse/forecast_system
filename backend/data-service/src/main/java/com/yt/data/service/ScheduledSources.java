package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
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
public class ScheduledSources {
    private final JdbcTemplate db;
    private final AuthorizationClient auth;
    public ScheduledSources(JdbcTemplate db,AuthorizationClient auth){this.db=db;this.auth=auth;}
    static boolean pauseReason(String reason){return Arrays.asList("DENIED","AUTH_EXPIRED","RATE_LIMIT").contains(reason);}
    private static final String SOURCES="SELECT CAST(p.source_id AS CHAR) id,s.name,CAST(j.worker_id AS CHAR) workerId,j.period_seconds periodSeconds,"
            +"CAST(COALESCE(j.version,0) AS CHAR) version,j.pause_reason pauseReason,j.last_success lastSuccess,j.gap_since gapSince,j.due_at dueAt "
            +"FROM scope_source_policy p JOIN source_channel s ON s.id=p.source_id LEFT JOIN scheduled_source j ON j.scope_id=p.scope_id AND j.source_id=p.source_id WHERE p.scope_id=?";
    public List<Map<String,Object>> list(Jwt jwt,long scope) {
        auth.check(jwt,Long.toString(scope),MANAGE_POLICY);
        return db.queryForList(SOURCES+" ORDER BY p.source_id",scope);
    }
    public List<Map<String,Object>> history(Jwt jwt,long scope,long source,long beforeId) {
        auth.check(jwt,Long.toString(scope),MANAGE_POLICY);
        return db.queryForList("SELECT CAST(id AS CHAR) id,action,reason,CAST(batch_id AS CHAR) batchId,gap_start gapStart,occurred_at occurredAt "
                +"FROM scheduled_source_event WHERE scope_id=? AND source_id=? AND id<? ORDER BY scheduled_source_event.id DESC LIMIT 100",scope,source,beforeId);
    }
    private boolean lockPolicy(long scope,long source) {
        List<Boolean> grant=db.queryForList("SELECT can_acquire FROM scope_source_policy WHERE scope_id=? AND source_id=? FOR UPDATE",Boolean.class,scope,source);
        if(grant.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return grant.get(0);
    }
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"定期任务状态已改变");}
    @Transactional
    public void configure(Jwt jwt,long scope,long source,JsonNode body) {
        auth.check(jwt,Long.toString(scope),MANAGE_POLICY);
        boolean allowed=lockPolicy(scope,source);
        if(!allowed)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"来源未获准取得");
        List<Map<String,Object>> current=db.queryForList("SELECT version,pause_reason FROM scheduled_source WHERE scope_id=? AND source_id=? FOR UPDATE",scope,source);
        long version=current.isEmpty()?0:((Number)current.get(0).get("version")).longValue();
        if(!body.path("version").asText().equals(Long.toString(version)))throw conflict();
        if("QUEUE".equals(body.path("action").asText())) {
            if(db.update("UPDATE scheduled_source SET due_at=UTC_TIMESTAMP(6),version=version+1 WHERE scope_id=? AND source_id=? AND pause_reason IS NULL AND (lease_until IS NULL OR lease_until<=UTC_TIMESTAMP(6))",scope,source)!=1)throw conflict();
            event(scope,source,jwt.getSubject(),"QUEUE",null,null);
        } else if("RESUME".equals(body.path("action").asText())) {
            if(current.isEmpty() || current.get(0).get("pause_reason")==null || !body.path("authorizationVerified").asBoolean(false))throw conflict();
            event(scope,source,jwt.getSubject(),"RESUME",current.get(0).get("pause_reason").toString(),null);
            db.update("UPDATE scheduled_source SET pause_reason=NULL,due_at=UTC_TIMESTAMP(6),version=version+1 WHERE scope_id=? AND source_id=?",scope,source);
        } else {
            long worker=body.path("workerId").asLong(); int seconds=body.path("periodSeconds").asInt();
            if(worker<=0 || seconds<1 || jwt.getSubject().equals(Long.toString(worker)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"须配置独立任务账号与有效周期");
            db.update("INSERT INTO scheduled_source(scope_id,source_id,worker_id,period_seconds,due_at) VALUES (?,?,?,?,UTC_TIMESTAMP(6)) "
                    +"ON DUPLICATE KEY UPDATE worker_id=VALUES(worker_id),period_seconds=VALUES(period_seconds),version=version+1,lease=NULL,lease_until=NULL",scope,source,worker,seconds);
            event(scope,source,jwt.getSubject(),"CONFIGURE",null,null);
        }
    }
    @Transactional
    public Map<String,Object> run(Jwt jwt,long scope,long source,JsonNode body) {
        auth.check(jwt,Long.toString(scope),UPLOAD);
        boolean allowed=lockPolicy(scope,source);
        List<Map<String,Object>> jobs=db.queryForList("SELECT worker_id,pause_reason,lease,(due_at<=UTC_TIMESTAMP(6) AND "
                +"(lease_until IS NULL OR lease_until<=UTC_TIMESTAMP(6))) due FROM scheduled_source WHERE scope_id=? AND source_id=? FOR UPDATE",scope,source);
        if(jobs.isEmpty() || !jwt.getSubject().equals(jobs.get(0).get("worker_id").toString()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<String,Object> job=jobs.get(0);
        String action=body.path("action").asText();
        if(job.get("pause_reason")!=null)return Collections.singletonMap("state","PAUSED");
        if(!allowed){pause(scope,source,jwt.getSubject(),"AUTH_EXPIRED");return Collections.singletonMap("state","PAUSED");}
        if("CLAIM".equals(action)) {
            if(((Number)job.get("due")).intValue()==0)return Collections.singletonMap("state","WAIT");
            String lease=UUID.randomUUID().toString();
            db.update("UPDATE scheduled_source SET lease=?,lease_until=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL 15 MINUTE) WHERE scope_id=? AND source_id=?",lease,scope,source);
            Map<String,Object> claim=new LinkedHashMap<>();claim.put("state","CLAIMED");claim.put("lease",lease);
            claim.put("source",db.queryForObject("SELECT name FROM source_channel WHERE id=?",String.class,source));return claim;
        }
        if(job.get("lease")==null || !job.get("lease").equals(body.path("lease").asText()))throw conflict();
        String reason=body.path("reason").asText("");
        if("PAUSE".equals(action) && pauseReason(reason)){pause(scope,source,jwt.getSubject(),reason);}
        else if("SUCCESS".equals(action)) {
            long batch=body.path("batchId").asLong();
            Integer count=db.queryForObject("SELECT COUNT(*) FROM import_batch b WHERE scope_id=? AND id=? AND status='COMMITTED' "
                    +"AND EXISTS(SELECT 1 FROM import_row r WHERE r.scope_id=b.scope_id AND r.batch_id=b.id AND r.source_id=?) "
                    +"AND NOT EXISTS(SELECT 1 FROM import_row r WHERE r.scope_id=b.scope_id AND r.batch_id=b.id AND (r.source_id IS NULL OR r.source_id<>?))",Integer.class,scope,batch,source,source);
            if(count==null || count!=1)throw conflict();
            event(scope,source,jwt.getSubject(),action,null,batch);
            db.update("UPDATE scheduled_source SET last_success=UTC_TIMESTAMP(6),gap_since=NULL,lease=NULL,lease_until=NULL,"
                    +"due_at=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL period_seconds SECOND) WHERE scope_id=? AND source_id=?",scope,source);
        } else if("FAILED".equals(action)) {
            event(scope,source,jwt.getSubject(),action,"IMPORT_FAILED",null);
            db.update("UPDATE scheduled_source SET gap_since=COALESCE(gap_since,due_at),lease=NULL,lease_until=NULL,"
                    +"due_at=DATE_ADD(UTC_TIMESTAMP(6),INTERVAL period_seconds SECOND) WHERE scope_id=? AND source_id=?",scope,source);
        } else throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        return Collections.singletonMap("state",action);
    }
    private void pause(long scope,long source,String actor,String reason) {
        db.update("UPDATE scheduled_source SET gap_since=COALESCE(gap_since,due_at),pause_reason=?,version=version+1,lease=NULL,lease_until=NULL WHERE scope_id=? AND source_id=?",reason,scope,source);
        event(scope,source,actor,"PAUSE",reason,null);
    }
    private void event(long scope,long source,String actor,String action,String reason,Long batch) {
        db.update("INSERT INTO scheduled_source_event(scope_id,source_id,actor_id,action,reason,batch_id,gap_start,occurred_at) "
                +"SELECT scope_id,source_id,?,?,?,?,gap_since,UTC_TIMESTAMP(6) FROM scheduled_source WHERE scope_id=? AND source_id=?",actor,action,reason,batch,scope,source);
    }
}
