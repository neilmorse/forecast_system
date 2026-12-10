package com.yt.data.controller;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import com.yt.data.security.AuthorizationClient;
import java.util.*;

@RestController
@RequestMapping("/api/scopes/{scope}/skill-dictionary")
public class SkillDictionaryController {
    private final JdbcTemplate db;
    private final AuthorizationClient auth;
    public SkillDictionaryController(JdbcTemplate db,AuthorizationClient auth){this.db=db;this.auth=auth;}
    private void check(Jwt jwt,long scope){auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.MANAGE_POLICY);}
    private ResponseStatusException conflict(){return new ResponseStatusException(HttpStatus.CONFLICT,"标签或版本冲突");}
    @GetMapping
    public List<Map<String,Object>> list(@PathVariable long scope,@AuthenticationPrincipal Jwt jwt) {
        check(jwt,scope);
        List<Map<String,Object>> rows=db.queryForList("SELECT CAST(id AS CHAR) id,label,category,CAST(version AS CHAR) version FROM skill_dictionary WHERE scope_id=? ORDER BY id",scope);
        Map<String,List<String>> aliases=new HashMap<>();
        db.query("SELECT CAST(tag_id AS CHAR),term FROM skill_dictionary_alias WHERE scope_id=? ORDER BY term",rs->{
            aliases.computeIfAbsent(rs.getString(1),key->new ArrayList<>()).add(rs.getString(2));},scope);
        for(Map<String,Object> row:rows)row.put("aliases",aliases.get(row.get("id")));
        return rows;
    }
    @PostMapping @Transactional
    public Map<String,String> write(@PathVariable long scope,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode input) {
        check(jwt,scope);
        long id=input.path("id").asLong(),version=input.path("version").asLong();
        String label=input.path("label").asText("").trim(),category=input.path("category").asText("").trim();
        if(label.isEmpty() || label.length()>191 || category.isEmpty() || category.length()>64 || !input.path("aliases").isArray() || input.path("aliases").size()>100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Set<String> terms=new TreeSet<>();terms.add(label);
        for(JsonNode alias:input.path("aliases")){String v=alias.asText("").trim();if(v.isEmpty() || v.length()>191)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);terms.add(v);}
        try{
            if(id==0){
                db.update("INSERT INTO skill_dictionary(scope_id,label,category) VALUES (?,?,?)",scope,label,category);
                id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);version=0;
            }else{
                if(db.update("UPDATE skill_dictionary SET label=?,category=?,version=version+1 WHERE scope_id=? AND id=? AND version=?",label,category,scope,id,version)!=1)throw conflict();
                db.update("DELETE FROM skill_dictionary_alias WHERE scope_id=? AND tag_id=?",scope,id);
            }
            for(String term:terms)db.update("INSERT INTO skill_dictionary_alias(scope_id,term,tag_id) VALUES (?,?,?)",scope,term,id);
        }catch(DuplicateKeyException e){throw conflict();}
        audit(scope,jwt,id,version+1,"TAG_SAVE");
        return Collections.singletonMap("id",Long.toString(id));
    }
    @PutMapping @Transactional
    public Map<String,String> merge(@PathVariable long scope,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode in){
        check(jwt,scope);
        long from=in.path("from").asLong(),to=in.path("to").asLong();
        if(from<=0 || to<=0 || from==to)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if(db.queryForList("SELECT id FROM skill_dictionary WHERE scope_id=? AND id IN (?,?) ORDER BY id FOR UPDATE",Long.class,scope,from,to).size()!=2)throw conflict();
        if(db.update("UPDATE skill_dictionary SET version=version+1 WHERE scope_id=? AND id=? AND version=?",scope,to,in.path("toVersion").asLong())!=1)throw conflict();
        db.update("UPDATE skill_dictionary_alias SET tag_id=? WHERE scope_id=? AND tag_id=?",to,scope,from);
        if(db.update("DELETE FROM skill_dictionary WHERE scope_id=? AND id=? AND version=?",scope,from,in.path("fromVersion").asLong())!=1)throw conflict();
        audit(scope,jwt,to,in.path("toVersion").asLong()+1,"TAG_MERGE");
        return Collections.singletonMap("id",Long.toString(to));
    }
    private void audit(long scope,Jwt jwt,long id,long version,String action){
        db.update("INSERT INTO business_audit(scope_id,actor_id,action,entity_id,version,occurred_at,detail) VALUES (?,?,?,?,?,UTC_TIMESTAMP(6),JSON_OBJECT())",scope,jwt.getSubject(),action,id,version);
    }
}
