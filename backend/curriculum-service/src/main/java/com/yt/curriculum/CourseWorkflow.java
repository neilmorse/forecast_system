package com.yt.curriculum;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/internal/scopes/{scope}")
public class CourseWorkflow {
    private final JdbcTemplate db;
    private static final String SUGGESTIONS="SELECT CAST(id AS CHAR) id,CAST(publication_id AS CHAR) publicationId,title,body,status,reason,CAST(version AS CHAR) version FROM suggestion WHERE scope_id=?";
    private static final String CATALOG_FIELDS="CAST(c.system_id AS CHAR) systemId,c.course_code code,c.category,c.semester,c.credits,c.hours,c.owner,";
    private static final String DRAFTS="SELECT CAST(d.id AS CHAR) id,CAST(s.publication_id AS CHAR) publicationId,CAST(d.suggestion_id AS CHAR) suggestionId,"
            +CATALOG_FIELDS+"CAST(c.id AS CHAR) courseId,CAST(d.syllabus AS CHAR) syllabus,c.name,CAST(d.base_version AS CHAR) baseVersion,CAST(d.version AS CHAR) version,d.status,CAST(d.teacher_id AS CHAR) teacherId,"
            +"d.body,d.skills,d.reason FROM course_draft d JOIN effective_course c ON c.id=d.course_id LEFT JOIN suggestion s ON s.id=d.suggestion_id WHERE d.scope_id=?";

    public CourseWorkflow(JdbcTemplate db) {this.db=db;}

    @GetMapping("/suggestions")
    public List<Map<String,Object>> suggestions(@PathVariable long scope) {
        return db.queryForList(SUGGESTIONS+" ORDER BY id+0 DESC",scope);
    }
    @PostMapping("/suggestions")
    @Transactional
    public Map<String,Object> create(@PathVariable long scope,@RequestParam long actor,@RequestBody JsonNode input) {
        db.update("INSERT INTO suggestion(scope_id,publication_id,title,body,status,actor_id,version,created_at) VALUES (?,?,?,?,'PROPOSED',?,1,UTC_TIMESTAMP(6))",
                scope,input.path("publicationId").asLong(),required(input,"title",191),required(input,"body",12000),actor);
        long id=db.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
        audit(scope,"SUGGESTION",id,actor,"PROPOSE",1,"",input);
        return db.queryForMap(SUGGESTIONS+" AND id=?",scope,id);
    }
    @PutMapping("/suggestions/{id}")
    @Transactional
    public Map<String,Object> decide(@PathVariable long scope,@PathVariable long id,@RequestParam long actor,@RequestBody JsonNode input) {
        Map<String,Object> row=one(SUGGESTIONS+" AND id=? FOR UPDATE",scope,id);
        long version=revision(row,input);
        if (!"PROPOSED".equals(row.get("status"))) throw conflict();
        String action=required(input,"action",16),reason=required(input,"reason",4000);
        if(!action.equals("ACCEPT") && !action.equals("RETURN")) throw invalid();
        db.update("UPDATE suggestion SET status=?,reason=?,version=version+1 WHERE scope_id=? AND id=?",
                action.equals("ACCEPT")?"ACCEPTED":"RETURNED",reason,scope,id);
        String course=input.path("course").asText("").trim();
        if(course.length()>191) throw invalid();
        if(action.equals("ACCEPT") && !course.isEmpty()) {
            db.update("INSERT INTO effective_course(scope_id,name,version) VALUES (?,?,0) ON DUPLICATE KEY UPDATE id=id",scope,course);
            Map<String,Object> target=db.queryForMap("SELECT id,version,skills,CAST(syllabus AS CHAR) syllabus FROM effective_course WHERE scope_id=? AND system_key=0 AND name=? FOR UPDATE",scope,course);
            db.update("INSERT INTO course_draft(scope_id,suggestion_id,course_id,base_version,version,status,body,skills,syllabus) VALUES (?,?,?,?,1,'DRAFT',?,?,?)",
                    scope,id,target.get("id"),target.get("version"),row.get("body"),target.get("skills"),target.get("syllabus"));
        }
        audit(scope,"SUGGESTION",id,actor,action,version+1,reason,input);
        return db.queryForMap(SUGGESTIONS+" AND id=?",scope,id);
    }

    @GetMapping("/course-drafts")
    public List<Map<String,Object>> drafts(@PathVariable long scope,@RequestParam long actor,@RequestParam boolean lead) {
        if(lead) return db.queryForList(DRAFTS+" ORDER BY d.id DESC",scope);
        return db.queryForList(DRAFTS+" AND (d.teacher_id IS NULL OR d.teacher_id=?) ORDER BY d.id DESC",scope,actor);
    }

    @PutMapping("/course-drafts/{id}")
    @Transactional
    public Map<String,Object> transition(@PathVariable long scope,@PathVariable long id,@RequestParam long actor,
                                         @RequestParam boolean lead,@RequestBody JsonNode input) {
        Map<String,Object> row=one(DRAFTS+" AND d.id=? FOR UPDATE",scope,id);
        long version=revision(row,input);
        String action=required(input,"action",16);
        String reason=input.path("reason").asText("");
        if(lead) {
            if(Long.toString(actor).equals(row.get("teacherId"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"须由其他负责人审批");
            if(!"PENDING".equals(row.get("status"))) throw conflict();
            if(!action.equals("RETURN") && !action.equals("APPROVE")) throw invalid();
            reason=required(input,"reason",4000);
            if(action.equals("APPROVE")) {
                int changed=db.update("UPDATE effective_course SET body=?,skills=?,syllabus=?,version=version+1,approved_by=?,effective_at=UTC_TIMESTAMP(6) "
                        +"WHERE scope_id=? AND id=? AND version=?",row.get("body"),row.get("skills"),row.get("syllabus"),actor,scope,row.get("courseId"),row.get("baseVersion"));
                if(changed!=1) throw conflict();
            }
            db.update("UPDATE course_draft SET status=?,reason=?,version=version+1 WHERE scope_id=? AND id=?",
                    action.equals("RETURN")?"RETURNED":"APPROVED",reason,scope,id);
        } else {
            if (row.get("teacherId")!=null && !Long.toString(actor).equals(row.get("teacherId"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            if(!Arrays.asList("DRAFT","RETURNED").contains(row.get("status"))) throw conflict();
            if(!action.equals("SAVE") && !action.equals("SUBMIT")) throw invalid();
            boolean partial=action.equals("SAVE") && row.get("suggestionId")==null;
            String content=partial ? CourseCatalog.field(input,"body",12000,false) : required(input,"body",12000);
            String skills=partial ? CourseCatalog.field(input,"skills",4000,false) : required(input,"skills",4000);
            String syllabus=input.has("syllabus") ? CourseCatalog.validSyllabus(input.path("syllabus")) : (String)row.get("syllabus");
            if (input.has("syllabus")) {
                List<String> names=new ArrayList<>();
                input.get("syllabus").get("points").forEach(point->names.add(point.get("name").asText().trim()));
                if (!skills.equals(String.join("、",names))) throw invalid();
            } else if (row.get("syllabus")!=null && !Objects.equals(skills,row.get("skills"))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"修改技能点时须提供对应的结构化大纲");
            }
            db.update("UPDATE course_draft SET status=?,body=?,skills=?,syllabus=?,version=version+1,teacher_id=? WHERE scope_id=? AND id=?",
                    action.equals("SUBMIT")?"PENDING":"DRAFT",content,skills,syllabus,actor,scope,id);
        }
        audit(scope,"COURSE_DRAFT",id,actor,action,version+1,reason,input);
        return db.queryForMap(DRAFTS+" AND d.id=?",scope,id);
    }
    @GetMapping("/courses")
    public List<Map<String,Object>> courses(@PathVariable long scope) {
        return db.queryForList("SELECT "+CATALOG_FIELDS+"CAST(c.id AS CHAR) id,name,body,skills,CAST(syllabus AS CHAR) syllabus,CAST(version AS CHAR) version,CAST(approved_by AS CHAR) approvedBy,"
                +"DATE_FORMAT(effective_at,'%Y-%m-%dT%H:%i:%s.%fZ') effectiveAt FROM effective_course c WHERE scope_id=? AND version>0 ORDER BY name",scope);
    }
    @GetMapping("/course-audit")
    public List<Map<String,Object>> history(@PathVariable long scope,@RequestParam(defaultValue="9223372036854775807") long beforeId) {
        return db.queryForList("SELECT CAST(id AS CHAR) id,CAST(actor_id AS CHAR) actorId,entity,CAST(entity_id AS CHAR) entityId,"
                +"action,CAST(version AS CHAR) version,reason,DATE_FORMAT(occurred_at,'%Y-%m-%dT%H:%i:%s.%fZ') occurredAt FROM course_audit WHERE scope_id=? AND id<? ORDER BY course_audit.id DESC LIMIT 100",scope,beforeId);
    }
    private Map<String,Object> one(String sql,long scope,long id) {
        List<Map<String,Object>> rows=db.queryForList(sql,scope,id);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    private static long revision(Map<String,Object> row,JsonNode input) {
        if(!input.path("version").asText().equals(row.get("version"))) throw conflict();
        return Long.parseLong(row.get("version").toString());
    }
    private void audit(long scope,String entity,long id,long actor,String action,long version,String reason,JsonNode snapshot) {
        db.update("INSERT INTO course_audit(scope_id,entity,entity_id,actor_id,action,version,reason,snapshot,occurred_at) VALUES (?,?,?,?,?,?,?,?,UTC_TIMESTAMP(6))",
                scope,entity,id,actor,action,version,reason,snapshot.toString());
    }
    private static String required(JsonNode input,String key,int limit) {
        JsonNode field=input.path(key);
        if(!field.isTextual() || field.asText().trim().isEmpty() || field.asText().length()>limit) throw invalid();
        return field.asText().trim();
    }
    private static ResponseStatusException conflict() {return new ResponseStatusException(HttpStatus.CONFLICT,"版本或审批状态已改变");}
    private static ResponseStatusException invalid() {return new ResponseStatusException(HttpStatus.BAD_REQUEST,"请核对操作和必填内容");}
}
