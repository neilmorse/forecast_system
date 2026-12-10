package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import com.yt.data.service.IndustryAnalysisService;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
import static com.yt.data.security.AuthorizationClient.Action.*;

@RestController
@RequestMapping("/api/scopes/{scope}")
public class CourseCatalogController {
    private final AuthorizationClient auth;
    private final BusinessServiceClient client;
    private final IndustryAnalysisService analysis;
    private final ObjectMapper json;
    public CourseCatalogController(AuthorizationClient auth,BusinessServiceClient client,IndustryAnalysisService analysis,ObjectMapper json) {
        this.auth=auth;
        this.client=client;
        this.analysis=analysis;
        this.json=json;
    }
    private JsonNode call(long scope,Jwt jwt,String resource,HttpMethod method,JsonNode input) {
        return client.exchange("curriculum-service","/internal/scopes/"+scope+"/"+resource+"?actor="+Long.parseLong(jwt.getSubject()),method,input);
    }
    @GetMapping("/course-systems")
    public JsonNode systems(@PathVariable long scope,@AuthenticationPrincipal Jwt jwt) {
        auth.check(jwt,Long.toString(scope),TEACHING_ANALYSIS);
        return call(scope,jwt,"course-systems",HttpMethod.GET,null);
    }
    @PostMapping("/course-systems")
    public JsonNode createSystem(@PathVariable long scope,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode input) {
        auth.check(jwt,Long.toString(scope),TEACHING_ANALYSIS);
        return call(scope,jwt,"course-systems",HttpMethod.POST,input);
    }
    @PostMapping("/course-systems/{system}/courses")
    public JsonNode createCourse(@PathVariable long scope,@PathVariable long system,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode input) {
        auth.check(jwt,Long.toString(scope),TEACHER_EDIT);
        return call(scope,jwt,"course-systems/"+system+"/courses",HttpMethod.POST,input);
    }
    @PostMapping("/courses/{id}/drafts")
    public JsonNode draft(@PathVariable long scope,@PathVariable long id,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode input) {
        auth.check(jwt,Long.toString(scope),TEACHER_EDIT);
        return call(scope,jwt,"courses/"+id+"/drafts",HttpMethod.POST,input);
    }
    private Set<String> teachingTags(Jwt jwt,long scope) {
        return analysis.query(jwt,scope,null,null,null,1,1,true).skills.keySet();
    }
    @GetMapping("/course-systems/{system}/tags")
    public JsonNode tags(@PathVariable long scope,@PathVariable long system,@AuthenticationPrincipal Jwt jwt) {
        Set<String> visible=teachingTags(jwt,scope);
        JsonNode saved=call(scope,jwt,"course-systems/"+system+"/tags",HttpMethod.GET,null);
        ArrayNode result=json.createArrayNode();
        for(JsonNode tag:saved) if(visible.contains(tag.asText())) result.add(tag.asText());
        return result;
    }
    @PostMapping("/course-systems/{system}/tags")
    public JsonNode sync(@PathVariable long scope,@PathVariable long system,@AuthenticationPrincipal Jwt jwt,@RequestBody JsonNode input) {
        ObjectNode body=json.createObjectNode().put("version",input.path("version").asText());
        body.set("tags",json.valueToTree(teachingTags(jwt,scope)));
        return call(scope,jwt,"course-systems/"+system+"/tags",HttpMethod.POST,body);
    }
}
