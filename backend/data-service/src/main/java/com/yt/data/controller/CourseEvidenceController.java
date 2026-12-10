package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import com.yt.data.service.TeachingEvidence;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static com.yt.data.security.AuthorizationClient.Action.*;

@RestController
@RequestMapping("/api/scopes/{scope}")
public class CourseEvidenceController {
    private final AuthorizationClient auth;
    private final BusinessServiceClient client;
    private final TeachingEvidence evidence;
    private final ObjectMapper json;
    public CourseEvidenceController(AuthorizationClient auth,BusinessServiceClient client,TeachingEvidence evidence,ObjectMapper json) {
        this.auth=auth;this.client=client;this.evidence=evidence;this.json=json;
    }
    private String path(long scope,String resource) {return "/internal/scopes/"+scope+"/"+resource;}
    @GetMapping("/course-evidence/{id}")
    public ObjectNode evidence(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id) {
        auth.check(jwt,Long.toString(scope),TEACHING_ANALYSIS);
        boolean lead=true;
        try {auth.check(jwt,Long.toString(scope),LEAD_REVIEW);}
        catch(ResponseStatusException e) { if(e.getStatus()!=HttpStatus.FORBIDDEN) throw e; lead=false; }
        return evidence.read(scope,id,lead,false);
    }
    @GetMapping("/course-coverage")
    public ObjectNode coverage(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestParam long courseId,@RequestParam long publicationId) {
        auth.check(jwt,Long.toString(scope),TEACHING_ANALYSIS);
        ObjectNode teaching=evidence.read(scope,publicationId,false,false);
        JsonNode saved=client.exchange("curriculum-service",path(scope,"course-coverage?courseId="+courseId+"&publicationId="+publicationId
                +"&publicationVersion="+teaching.path("publicationVersion").asLong()),HttpMethod.GET,null);
        teaching.set("course",saved.get("course"));
        ArrayNode rows=teaching.putArray("assessments");
        for(JsonNode row:saved.path("assessments")) if (supports(teaching,row)) rows.add(row);
        return teaching;
    }
    private boolean supports(JsonNode teaching,JsonNode assessment) {
        String field=assessment.path("field").asText(),ability=assessment.path("ability").asText("").trim();
        return Arrays.asList("skillRequirements","descriptionExcerpt").contains(field) && !ability.isEmpty()
                && teaching.path("fields").path(field).asText("").contains(ability);
    }
    @PutMapping("/course-coverage") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void assess(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) {
        auth.check(jwt,Long.toString(scope),TEACHER_EDIT);
        JsonNode teaching=evidence.read(scope,body.path("publicationId").asLong(),false,false);
        if(!teaching.path("publicationVersion").equals(body.path("publicationVersion"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(!supports(teaching,body)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"能力原词须来自可见教学依据");
        client.exchange("curriculum-service",path(scope,"course-coverage?actor="+Long.parseLong(jwt.getSubject())),HttpMethod.PUT,body);
    }
    @GetMapping("/course-model-grants")
    public JsonNode grants(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope) {
        auth.check(jwt,Long.toString(scope),MANAGE_POLICY);
        return client.exchange("curriculum-service",path(scope,"course-model-grants"),HttpMethod.GET,null);
    }
    @PutMapping("/course-model-grants/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void grant(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id,@RequestBody JsonNode body) {
        auth.check(jwt,Long.toString(scope),MANAGE_POLICY);
        client.exchange("curriculum-service",path(scope,"course-model-grants/"+id+"?actor="+Long.parseLong(jwt.getSubject())),HttpMethod.PUT,body);
    }
    @PostMapping("/course-drafts/{id}/generate")
    public JsonNode generate(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable long id,@RequestBody JsonNode expected) {
        auth.check(jwt,Long.toString(scope),TEACHER_EDIT);
        String coursePath=path(scope,"model-course/"+id+"?actor="+Long.parseLong(jwt.getSubject()));
        JsonNode course=client.exchange("curriculum-service",coursePath,HttpMethod.GET,null);
        if (!expected.path("version").equals(course.path("draftVersion"))) throw new ResponseStatusException(HttpStatus.CONFLICT);
        long publication=course.path("publicationId").asLong();
        JsonNode job=evidence.read(scope,publication,false,true);
        if (!job.path("hasContext").asBoolean()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"模型缺少获准的岗位语境");
        ObjectNode input=json.createObjectNode();
        input.set("courseBody",course.get("body"));input.set("courseSkills",course.get("skills"));input.set("job",job.get("fields"));
        JsonNode generated=client.exchange("ai-service",path(scope,"course-proposal"),HttpMethod.POST,input);
        auth.check(jwt,Long.toString(scope),TEACHER_EDIT);
        if (!course.equals(client.exchange("curriculum-service",coursePath,HttpMethod.GET,null)) || !job.equals(evidence.read(scope,publication,false,true)))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"生成期间依据、用途或草稿已改变");
        return generated;
    }
}
