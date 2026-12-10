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
public class CourseEvidenceWorkflow {
    private final JdbcTemplate db;
    public CourseEvidenceWorkflow(JdbcTemplate db) {this.db=db;}
    private static final String COURSE="SELECT CAST(id AS CHAR) id,name,body,skills,CAST(version AS CHAR) version "
            +"FROM effective_course WHERE scope_id=? AND id=? AND version>0";
    private Map<String,Object> course(long scope,long course,boolean lock) {
        List<Map<String,Object>> rows=db.queryForList(COURSE+(lock?" FOR UPDATE":""),scope,course);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return rows.get(0);
    }
    @GetMapping("/course-model-grants")
    public List<Map<String,Object>> grants(@PathVariable long scope) {
        return db.queryForList("SELECT CAST(c.id AS CHAR) id,c.name,CAST(c.version AS CHAR) courseVersion,"
                +"COALESCE(g.allowed,0) allowed,CAST(COALESCE(g.version,0) AS CHAR) version FROM effective_course c "
                +"LEFT JOIN course_model_grant g ON g.scope_id=c.scope_id AND g.course_id=c.id AND g.course_version=c.version "
                +"WHERE c.scope_id=? AND c.version>0 ORDER BY c.name",scope);
    }
    @PutMapping("/course-model-grants/{course}") @Transactional
    public void grant(@PathVariable long scope,@PathVariable long course,@RequestParam long actor,@RequestBody JsonNode body) {
        Map<String,Object> current=course(scope,course,true);
        requireVersion(current.get("version"),body,"courseVersion");
        if (!body.path("allowed").isBoolean()) throw invalid();
        List<String> old=db.queryForList("SELECT CAST(version AS CHAR) FROM course_model_grant WHERE scope_id=? AND course_id=? AND course_version=?",
                String.class,scope,course,current.get("version"));
        requireVersion(old.isEmpty()?"0":old.get(0),body,"version");
        db.update("INSERT INTO course_model_grant VALUES (?,?,?,?,1,?,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE "
                +"allowed=VALUES(allowed),actor_id=VALUES(actor_id),version=version+1,granted_at=UTC_TIMESTAMP(6)",
                scope,course,current.get("version"),body.get("allowed").asBoolean(),actor);
        db.update("INSERT INTO course_audit(scope_id,entity,entity_id,actor_id,action,version,reason,snapshot,occurred_at) "
                +"VALUES (?,'COURSE',?,?,'MODEL_GRANT',?,'',?,UTC_TIMESTAMP(6))",scope,course,actor,body.path("version").asLong()+1,body.toString());
    }
    @GetMapping("/model-course/{id}")
    public Map<String,Object> modelCourse(@PathVariable long scope,@PathVariable long id,@RequestParam long actor) {
        List<Map<String,Object>> rows=db.queryForList("SELECT CAST(s.publication_id AS CHAR) publicationId,c.body,c.skills,CAST(c.version AS CHAR) courseVersion,"
                +"CAST(d.version AS CHAR) draftVersion,CAST(g.version AS CHAR) grantVersion FROM course_draft d JOIN suggestion s ON s.id=d.suggestion_id "
                +"JOIN effective_course c ON c.id=d.course_id AND c.scope_id=d.scope_id AND c.version=d.base_version JOIN course_model_grant g "
                +"ON g.course_id=c.id AND g.course_version=c.version AND g.scope_id=c.scope_id AND g.allowed "
                +"WHERE d.scope_id=? AND d.id=? AND d.status IN ('DRAFT','RETURNED') AND (d.teacher_id IS NULL OR d.teacher_id=?)",scope,id,actor);
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"当前课程版本未获准或草稿不可编辑");
        return rows.get(0);
    }
    @GetMapping("/course-coverage")
    public Map<String,Object> coverage(@PathVariable long scope,@RequestParam long courseId,@RequestParam long publicationId,
                                       @RequestParam long publicationVersion) {
        Map<String,Object> result=new LinkedHashMap<>();
        Map<String,Object> course=course(scope,courseId,false);
        result.put("course",course);
        result.put("assessments",db.queryForList("SELECT evidence_field field,ability,conclusion,basis,CAST(version AS CHAR) version,CAST(teacher_id AS CHAR) teacherId "
                +"FROM course_coverage WHERE scope_id=? AND course_id=? AND course_version=? AND publication_id=? AND publication_version=? ORDER BY id",
                scope,courseId,course.get("version"),publicationId,publicationVersion));
        return result;
    }
    @PutMapping("/course-coverage") @Transactional
    public void assess(@PathVariable long scope,@RequestParam long actor,@RequestBody JsonNode body) {
        long id=body.path("courseId").asLong();
        Map<String,Object> course=course(scope,id,true);
        requireVersion(course.get("version"),body,"courseVersion");
        String conclusion=body.path("conclusion").asText(),ability=body.path("ability").asText("").trim(),basis=body.path("basis").asText("").trim();
        if(!Arrays.asList("UNVERIFIED","COVERED","GAP").contains(conclusion) || ability.isEmpty() || ability.length()>191 ||
                basis.length()>4000 || (!"UNVERIFIED".equals(conclusion) && basis.isEmpty())) throw invalid();
        Object[] key={scope,id,course.get("version"),body.path("publicationId").asLong(),body.path("publicationVersion").asLong(),body.path("field").asText(),ability};
        List<String> old=db.queryForList("SELECT CAST(version AS CHAR) FROM course_coverage WHERE scope_id=? AND course_id=? AND course_version=? "
                +"AND publication_id=? AND publication_version=? AND evidence_field=? AND ability=?",String.class,key);
        requireVersion(old.isEmpty()?"0":old.get(0),body,"version");
        List<Object> values=new ArrayList<>(Arrays.asList(key));Collections.addAll(values,conclusion,basis,actor);
        db.update("INSERT INTO course_coverage(scope_id,course_id,course_version,publication_id,publication_version,evidence_field,ability,conclusion,basis,teacher_id,version,assessed_at) "
                +"VALUES (?,?,?,?,?,?,?,?,?,?,1,UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE conclusion=VALUES(conclusion),basis=VALUES(basis),"
                +"teacher_id=VALUES(teacher_id),version=version+1,assessed_at=UTC_TIMESTAMP(6)",values.toArray());
    }
    private static void requireVersion(Object actual,JsonNode body,String key) {
        if(!Objects.equals(actual,body.path(key).asText())) throw new ResponseStatusException(HttpStatus.CONFLICT,"版本已改变");
    }
    private static ResponseStatusException invalid() {return new ResponseStatusException(HttpStatus.BAD_REQUEST,"请核对结论、能力与依据");}
}
