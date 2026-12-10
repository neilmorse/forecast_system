package com.yt.ai;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;
import java.util.*;

@RestController
@RequestMapping("/internal/scopes/{scope}")
public class ModelRegistry {
    private final JdbcTemplate db;
    private final ModelCredentials credentials;
    private final Set<String> allowed=new LinkedHashSet<>();
    private final String oldKey;
    private static final String ROUTE="SELECT CAST(primary_id AS CHAR) primaryId,CAST(backup_id AS CHAR) backupId,enabled,threshold_count thresholdCount,on_backup onBackup,notes,CAST(version AS CHAR) version FROM model_route WHERE scope_id=?";
    public ModelRegistry(JdbcTemplate db,@Value("${MODEL_CREDENTIAL_KEY:}") String key,@Value("${TOKEASY_API_KEY:}") String oldKey,
                         @Value("${MODEL_ALLOWED_ENDPOINTS:https://tokeasy.ai/v1}") String endpoints) {
        this.db=db;this.credentials=new ModelCredentials(key);this.oldKey=oldKey;
        for(String raw:endpoints.split(",")) {
            String url=raw.trim(); URI uri=URI.create(url);
            if(!"https".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getQuery()!=null || uri.getFragment()!=null || url.endsWith("/"))
                throw new IllegalArgumentException("模型端点必须是获准的 HTTPS Base URL");
            allowed.add(url);
        }
    }
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"请检查模型配置与凭据");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"模型配置已变化或仍被路由使用");}
    private void lock(long scope){
        db.update("INSERT INTO model_route(scope_id) VALUES (?) ON DUPLICATE KEY UPDATE scope_id=VALUES(scope_id)",scope);
        db.queryForObject("SELECT scope_id FROM model_route WHERE scope_id=? FOR UPDATE",Long.class,scope);
    }
    @GetMapping("/model-audit")
    public List<Map<String,Object>> audit(@PathVariable long scope,@RequestParam long beforeId) {
        return db.queryForList("SELECT CAST(id AS CHAR) id,CAST(actor_id AS CHAR) actorId,action,CAST(entity_id AS CHAR) entityId,"
                +"CAST(version AS CHAR) version,DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%sZ') occurredAt "
                +"FROM model_management_audit WHERE scope_id=? AND id<? ORDER BY model_management_audit.id DESC LIMIT 100",scope,beforeId);
    }
    @GetMapping("/model-connections")
    public Map<String,Object> inventory(@PathVariable long scope) {
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("connections",db.queryForList("SELECT CAST(c.id AS CHAR) id,c.model,c.endpoint,c.provider,c.notes,c.enabled,c.monthly_quota quota,c.warning_percent warningPercent,CAST(c.version AS CHAR) version,"
                +"COALESCE(u.calls,0) calls,u.tokens FROM model_connection c LEFT JOIN (SELECT connection_id,COUNT(*) calls,SUM(tokens) tokens FROM model_invocation "
                +"WHERE scope_id=? AND occurred_at>=DATE_FORMAT(UTC_TIMESTAMP(),'%Y-%m-01') GROUP BY connection_id) u ON u.connection_id=c.id WHERE c.scope_id=? ORDER BY c.id",scope,scope));
        List<Map<String,Object>> routes=db.queryForList(ROUTE,scope);
        Map<String,Object> empty=new HashMap<>();empty.put("version","0");empty.put("enabled",false);empty.put("thresholdCount",2);
        result.put("route",routes.isEmpty()?empty:routes.get(0));result.put("allowedEndpoints",allowed);
        return result;
    }
    private String text(JsonNode input,String name,int max,boolean required) {
        String s=input.path(name).asText("").trim();
        if(s.length()>max || required && s.isEmpty())throw invalid();
        return s;
    }
    @PostMapping("/model-connections") @Transactional
    public Map<String,Object> add(@PathVariable long scope,@RequestParam long actor,@RequestBody JsonNode body) {
        return save(scope,actor,null,body);
    }
    @PutMapping("/model-connections/{id}") @Transactional
    public Map<String,Object> edit(@PathVariable long scope,@PathVariable long id,@RequestParam long actor,@RequestBody JsonNode body) {
        return save(scope,actor,id,body);
    }
    private Map<String,Object> save(long scope,long actor,Long id,JsonNode input) {
        String endpoint=text(input,"endpoint",255,true),model=text(input,"model",150,true),provider=text(input,"provider",80,true),
            notes=text(input,"notes",1000,false),key=text(input,"apiKey",4096,false);
        if(!allowed.contains(endpoint) || !model.matches("[A-Za-z0-9_./:-]+") || !input.path("enabled").isBoolean())throw invalid();
        long quota=input.path("quota").asLong(0);
        int warning=input.path("warningPercent").asInt(80);
        if(quota<0 || quota>1000000000000L || warning<1 || warning>100)throw invalid();
        boolean enabled=input.get("enabled").asBoolean();
        lock(scope);
        Map<String,Object> route=db.queryForMap(ROUTE,scope);
        byte[] cipher=key.isEmpty()?null:credentials.seal(scope,key);
        try {
            if(id==null) {
                if(cipher==null)throw invalid();
                db.update("INSERT INTO model_connection(scope_id,endpoint,model,provider,enabled,secret_value,notes,monthly_quota,warning_percent) VALUES (?,?,?,?,?,?,?,?,?)",scope,endpoint,model,provider,enabled,cipher,notes,quota,warning);
                id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
            } else {
                boolean used=id.toString().equals(route.get("primaryId")) || id.toString().equals(route.get("backupId"));
                if(!enabled && used)throw conflict();
                if(db.update("UPDATE model_connection SET endpoint=?,model=?,provider=?,enabled=?,secret_value=COALESCE(?,secret_value),notes=?,monthly_quota=?,warning_percent=?,version=version+1 "
                        +"WHERE scope_id=? AND id=? AND version=? AND (endpoint=? OR ? IS NOT NULL)",endpoint,model,provider,enabled,cipher,notes,quota,warning,scope,id,input.path("version").asLong(-1),endpoint,cipher)!=1)throw conflict();
            }
        }catch(DuplicateKeyException duplicate){throw conflict();}
        if(enabled && route.get("primaryId")==null)db.update("UPDATE model_route SET primary_id=? WHERE scope_id=?",id,scope);
        updateVersion(scope,actor,"MODEL_SAVE",id);
        return inventory(scope);
    }
    @PutMapping("/model-routing") @Transactional
    public Map<String,Object> route(@PathVariable long scope,@RequestParam long actor,@RequestBody JsonNode input) {
        long primary=input.path("primaryId").asLong(),backup=input.path("backupId").asLong();
        int threshold=input.path("thresholdCount").asInt();
        if(!input.path("enabled").isBoolean() || threshold<1 || threshold>5 || primary<=0 || primary==backup)throw invalid();
        boolean enabled=input.get("enabled").asBoolean();
        if(enabled && backup<=0)throw invalid();
        lock(scope);
        for(long id:new long[]{primary,backup})if(id>0 && db.queryForObject("SELECT COUNT(*) FROM model_connection WHERE scope_id=? AND id=? AND enabled=1",Integer.class,scope,id)!=1)throw invalid();
        if(db.update("UPDATE model_route SET primary_id=?,backup_id=?,threshold_count=?,enabled=?,notes=?,failures=0,on_backup=0 WHERE scope_id=? AND version=?",
            primary,backup<=0?null:backup,threshold,enabled,text(input,"notes",1000,false),scope,input.path("version").asLong(-1))!=1)throw conflict();
        updateVersion(scope,actor,"ROUTE_SAVE",primary);
        return inventory(scope);
    }
    private void updateVersion(long scope,long actor,String action,long id) {
        db.update("UPDATE model_route SET version=version+1 WHERE scope_id=?",scope);
        db.update("INSERT INTO model_management_audit(scope_id,actor_id,action,entity_id,version,occurred_at) SELECT scope_id,?,?,?,version,UTC_TIMESTAMP(6) FROM model_route WHERE scope_id=?",actor,action,id,scope);
        db.update("INSERT INTO model_config(scope_id,version,endpoint,model,actor_id,configured_at) SELECT r.scope_id,1,c.endpoint,c.model,?,UTC_TIMESTAMP(6) FROM model_route r JOIN model_connection c ON c.id=r.primary_id WHERE r.scope_id=? "
                +"ON DUPLICATE KEY UPDATE version=model_config.version+1,endpoint=VALUES(endpoint),model=VALUES(model),actor_id=VALUES(actor_id),configured_at=VALUES(configured_at)",actor,scope);
        db.update("INSERT INTO model_config_audit SELECT scope_id,version,actor_id,endpoint,model,configured_at FROM model_config WHERE scope_id=?",scope);
    }
    // Old clients select the one approved TokEasy endpoint and continue to use its deployment credential.
    void configureLegacy(long scope,long actor,String model,String version){
        lock(scope);
        List<String> versions=db.queryForList("SELECT CAST(version AS CHAR) FROM model_config WHERE scope_id=?",String.class,scope);
        if(!version.equals(versions.isEmpty()?"0":versions.get(0)))throw conflict();
        String endpoint="https://tokeasy.ai/v1";
        if(!allowed.contains(endpoint))throw invalid();
        db.update("INSERT INTO model_connection(scope_id,model,provider,endpoint,enabled,notes) VALUES (?,?,'TokEasy',?,1,'') ON DUPLICATE KEY UPDATE enabled=1,version=version+1",scope,model,endpoint);
        long primary=db.queryForObject("SELECT id FROM model_connection WHERE scope_id=? AND model=? AND endpoint=?",Long.class,scope,model,endpoint);
        db.update("UPDATE model_route SET primary_id=?,backup_id=NULL,enabled=0,on_backup=0,failures=0 WHERE scope_id=?",primary,scope);
        updateVersion(scope,actor,"MODEL_SELECT",primary);
    }
    static class Target {
        long id,routeVersion; String model,endpoint,credential; boolean primary,failover;
    }
    Target target(long scope,String configVersion) {
        List<Target> result=db.query("SELECT c.*,r.version route_version,r.on_backup,r.enabled route_enabled FROM model_route r JOIN model_connection c ON c.scope_id=r.scope_id "
            +"AND c.id=IF(r.enabled AND r.on_backup,r.backup_id,r.primary_id) JOIN model_config m ON m.scope_id=r.scope_id WHERE r.scope_id=? AND c.enabled AND m.version=?",(row,i)->{
            Target t=new Target();t.id=row.getLong("id");t.routeVersion=row.getLong("route_version");t.model=row.getString("model");t.endpoint=row.getString("endpoint");
            if(!allowed.contains(t.endpoint))throw new IllegalStateException("模型端点未获准");
            byte[] sealed=row.getBytes("secret_value");t.credential=sealed==null && "https://tokeasy.ai/v1".equals(t.endpoint)?oldKey:sealed==null?"":credentials.open(scope,sealed);
            t.primary=!row.getBoolean("on_backup");t.failover=row.getBoolean("route_enabled");return t;
        },scope,configVersion);
        if(result.isEmpty())throw new IllegalStateException("模型配置已变化，请重试");
        return result.get(0);
    }
    @Transactional
    public boolean record(long scope,Target t,String request,boolean success,boolean temporary,Long tokens) {
        db.update("INSERT INTO model_invocation(scope_id,connection_id,model,request_ref,success,tokens,occurred_at) VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(6))",scope,t.id,t.model,request,success,tokens);
        if(!t.primary || !t.failover)return false;
        if(success || !temporary) {
            db.update("UPDATE model_route SET failures=0 WHERE scope_id=? AND version=? AND on_backup=0",scope,t.routeVersion);
            return false;
        }
        db.update("UPDATE model_route SET on_backup=(failures+1>=threshold_count),failures=failures+1 WHERE scope_id=? AND version=? AND on_backup=0",scope,t.routeVersion);
        return db.queryForObject("SELECT COUNT(*) FROM model_route WHERE scope_id=? AND version=? AND on_backup=1",Integer.class,scope,t.routeVersion)>0;
    }
}
