package com.yt.curriculum;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/internal/scopes/{scope}")
public class CourseCatalog {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public CourseCatalog(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @GetMapping("/course-systems")
    public List<Map<String,Object>> systems(@PathVariable long scope) {
        return db.queryForList("SELECT CAST(id AS CHAR) id,major,academic_year academicYear,version_label version,notes,"
                + "CAST(tag_revision AS CHAR) tagRevision,DATE_FORMAT(synced_at,'%Y-%m-%dT%H:%i:%s.%fZ') syncedAt "
                + "FROM course_system WHERE scope_id=? ORDER BY id+0 DESC", scope);
    }

    @PostMapping("/course-systems")
    @Transactional
    public Map<String,String> createSystem(@PathVariable long scope, @RequestParam long actor, @RequestBody JsonNode input) {
        try {
            db.update("INSERT INTO course_system(scope_id,major,academic_year,version_label,notes,tags) VALUES (?,?,?,?,?,JSON_ARRAY())",
                    scope, field(input,"major",191,true), field(input,"academicYear",32,true),
                    field(input,"version",32,true), field(input,"notes",4000,false));
        } catch (DuplicateKeyException e) { throw conflict("该专业、学年和版本的课程体系已存在"); }
        long id = lastId();
        audit(scope,id,actor,"COURSE_SYSTEM","CREATE",1,input);
        return idResult(id);
    }

    private void lockSystem(long scope,long id) {
        if (db.queryForList("SELECT id FROM course_system WHERE scope_id=? AND id=? FOR UPDATE",scope,id).isEmpty()) throw missing();
    }

    @PostMapping("/course-systems/{system}/courses")
    @Transactional
    public Map<String,String> createCourse(@PathVariable long scope,@PathVariable long system,@RequestParam long actor,@RequestBody JsonNode input) {
        String category = field(input,"category",16,true);
        if (!Arrays.asList("专业核心课","专业方向课","实践课程").contains(category)) throw invalid("课程目录");
        int semester = integer(input,"semester",1,12);
        Integer hours = input.hasNonNull("hours") ? integer(input,"hours",1,10000) : null;
        BigDecimal credits = null;
        if (input.hasNonNull("credits")) {
            JsonNode value = input.path("credits");
            if (!value.isNumber()) throw invalid("学分");
            credits = value.decimalValue().stripTrailingZeros();
            if (credits.signum()<0 || credits.scale()>1 || credits.compareTo(new BigDecimal("9999.9"))>0) throw invalid("学分");
        }
        lockSystem(scope,system);
        try {
            db.update("INSERT INTO effective_course(scope_id,system_id,name,course_code,category,semester,credits,hours,owner,version) VALUES (?,?,?,?,?,?,?,?,?,0)",
                    scope,system,field(input,"name",191,true),field(input,"code",64,true),category,semester,credits,hours,field(input,"owner",191,false));
        } catch (DuplicateKeyException e) { throw conflict("课程体系中已有相同课程名称或编码"); }
        long course = lastId();
        ObjectNode syllabus = json.createObjectNode().put("outline",field(input,"outline",12000,false));
        syllabus.putArray("units");
        syllabus.putArray("points");
        db.update("INSERT INTO course_draft(scope_id,course_id,base_version,version,status,teacher_id,body,syllabus) VALUES (?,?,0,1,'DRAFT',?,?,?)",
                scope,course,actor,field(input,"objective",12000,false),syllabus.toString());
        long id = lastId();
        audit(scope,id,actor,"COURSE_DRAFT","CREATE",1,input);
        return idResult(id);
    }

    @PostMapping("/courses/{course}/drafts")
    @Transactional
    public Map<String,String> updateDraft(@PathVariable long scope,@PathVariable long course,@RequestParam long actor,@RequestBody JsonNode input) {
        List<Map<String,Object>> courses = db.queryForList("SELECT version,body,skills,CAST(syllabus AS CHAR) syllabus FROM effective_course WHERE scope_id=? AND id=? AND version>0 FOR UPDATE",scope,course);
        if (courses.isEmpty()) throw missing();
        Map<String,Object> current = courses.get(0);
        if (!current.get("version").toString().equals(input.path("version").asText())) throw conflict("课程版本已改变");
        List<Long> open = db.queryForList("SELECT id FROM course_draft WHERE scope_id=? AND course_id=? AND suggestion_id IS NULL AND teacher_id=? AND status IN ('DRAFT','RETURNED','PENDING') AND base_version=? ORDER BY id DESC LIMIT 1",
                Long.class,scope,course,actor,current.get("version"));
        if (!open.isEmpty()) return idResult(open.get(0));
        db.update("INSERT INTO course_draft(scope_id,course_id,base_version,version,status,teacher_id,body,skills,syllabus) VALUES (?,?,?,1,'DRAFT',?,?,?,?)",
                scope,course,current.get("version"),actor,current.get("body"),current.get("skills"),current.get("syllabus"));
        long id = lastId();
        audit(scope,id,actor,"COURSE_DRAFT","CREATE",1,input);
        return idResult(id);
    }

    @GetMapping("/course-systems/{system}/tags")
    public JsonNode tags(@PathVariable long scope,@PathVariable long system) throws java.io.IOException {
        List<String> tags = db.queryForList("SELECT CAST(tags AS CHAR) FROM course_system WHERE scope_id=? AND id=?",String.class,scope,system);
        if (tags.isEmpty()) throw missing();
        return json.readTree(tags.get(0));
    }

    @PostMapping("/course-systems/{system}/tags")
    @Transactional
    public JsonNode sync(@PathVariable long scope,@PathVariable long system,@RequestParam long actor,@RequestBody JsonNode input) {
        lockSystem(scope,system);
        JsonNode tags = input.path("tags");
        if (!tags.isArray()) throw invalid("产业标签");
        int changed = db.update("UPDATE course_system SET tags=?,tag_revision=tag_revision+1,synced_at=UTC_TIMESTAMP(6) WHERE scope_id=? AND id=? AND CAST(tag_revision AS CHAR)=?",
                tags.toString(),scope,system,input.path("version").asText());
        if (changed!=1) throw conflict("同步版本已改变，请刷新后重试");
        audit(scope,system,actor,"COURSE_SYSTEM","SYNC_TAGS",input.path("version").asLong()+1,json.createObjectNode().put("count",tags.size()));
        return tags;
    }

    static String validSyllabus(JsonNode syllabus) {
        field(syllabus,"outline",12000,false);
        JsonNode points=syllabus.path("points"),units=syllabus.path("units");
        if (!points.isArray() || !units.isArray() || points.size()>200 || units.size()>200 || syllabus.toString().length()>120000) throw invalid("课程大纲");
        Set<String> codes=new HashSet<>();
        for (JsonNode point:points) {
            if (!codes.add(field(point,"code",64,true))) throw invalid("重复的技能点编码");
            field(point,"name",191,true);
            field(point,"module",191,false);
            field(point,"goal",2000,false);
            if (point.has("tagIds")) {
                JsonNode links=point.get("tagIds");
                if (!links.isArray() || links.size()>200) throw invalid("关联标签");
                for (JsonNode key:links) if (!key.isTextual() || !key.asText().matches("[0-9a-f]{64}")) throw invalid("关联标签");
            }
        }
        for (JsonNode unit:units) {
            field(unit,"name",191,true);
            integer(unit,"hours",1,10000);
        }
        return syllabus.toString();
    }

    private static int integer(JsonNode input,String key,int min,int max) {
        JsonNode value=input.path(key);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt()<min || value.asInt()>max) throw invalid(key);
        return value.asInt();
    }
    static String field(JsonNode input,String key,int limit,boolean required) {
        JsonNode value=input.path(key);
        if (value.isMissingNode() && !required) return "";
        if (!value.isTextual() || value.textValue().length()>limit || (required && value.textValue().trim().isEmpty())) throw invalid(key);
        return value.textValue().trim();
    }
    private void audit(long scope,long id,long actor,String entity,String action,long version,JsonNode input) {
        db.update("INSERT INTO course_audit(scope_id,entity,entity_id,actor_id,action,version,reason,snapshot,occurred_at) VALUES (?,?,?,?,?,?,'',?,UTC_TIMESTAMP(6))",
                scope,entity,id,actor,action,version,input.toString());
    }
    private long lastId() { return db.queryForObject("SELECT LAST_INSERT_ID()",Long.class); }
    private static Map<String,String> idResult(long id) { return Collections.singletonMap("id",Long.toString(id)); }
    private static ResponseStatusException invalid(String field) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"请核对 "+field); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"未找到课程或体系"); }
    private static ResponseStatusException conflict(String message) { return new ResponseStatusException(HttpStatus.CONFLICT,message); }
}
