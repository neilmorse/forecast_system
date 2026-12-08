package com.yt.data.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import com.yt.data.service.PublicationQueryService;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.stream.Collectors;
import static com.yt.data.security.AuthorizationClient.Action.*;

@RestController
@RequestMapping("/api/scopes/{scope}")
public class CourseWorkflowController {
    private final AuthorizationClient auth;
    private final BusinessServiceClient client;
    private final SourcePolicyMapper sources;
    private final PublicationQueryService projection;
    private final ObjectMapper json;

    public CourseWorkflowController(AuthorizationClient auth,BusinessServiceClient client,SourcePolicyMapper sources,
                                   PublicationQueryService projection,ObjectMapper json) {
        this.auth=auth; this.client=client; this.sources=sources; this.projection=projection; this.json=json;
    }
    private boolean lead(Jwt jwt,long scope) {
        try { auth.check(jwt,Long.toString(scope),LEAD_REVIEW); return true; }
        catch(ResponseStatusException error) {
            if(error.getStatus()!=HttpStatus.FORBIDDEN) throw error;
            auth.check(jwt,Long.toString(scope),TEACHER_EDIT); return false;
        }
    }
    private JsonNode call(Jwt jwt,long scope,String operation,boolean lead,HttpMethod method,JsonNode input) {
        String path="/internal/scopes/"+scope+"/"+operation+"?actor="+Long.parseLong(jwt.getSubject())+"&lead="+lead;
        return client.exchange("curriculum-service",path,method,input);
    }
    private boolean visible(long scope,long id,Map<Long,SourcePolicyMapper.DisplayPolicy> allowed) {
        return projection.isVisible(scope,id,allowed);
    }
    private Map<Long,SourcePolicyMapper.DisplayPolicy> sources(long scope) {
        return sources.teachingPolicies(scope).stream().collect(Collectors.toMap(policy->policy.sourceId,policy->policy));
    }

    @GetMapping("/{operation:suggestions|course-drafts|courses|course-audit}")
    public JsonNode read(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable String operation) {
        boolean lead;
        if(operation.equals("course-audit")) { auth.check(jwt,Long.toString(scope),READ_AUDIT); lead=false; }
        else lead=lead(jwt,scope);
        JsonNode records=call(jwt,scope,operation,lead,HttpMethod.GET,null);
        if(operation.equals("courses") || operation.equals("course-audit")) return records;
        Map<Long,SourcePolicyMapper.DisplayPolicy> allowed=sources(scope);
        ArrayNode result=json.createArrayNode();
        for(JsonNode record:records) if(visible(scope,record.path("publicationId").asLong(),allowed)) result.add(record);
        return result;
    }

    @PostMapping("/suggestions")
    public JsonNode create(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@RequestBody JsonNode body) {
        auth.check(jwt,Long.toString(scope),LEAD_REVIEW);
        if(!visible(scope,body.path("publicationId").asLong(),sources(scope))) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return call(jwt,scope,"suggestions",true,HttpMethod.POST,body);
    }

    @PutMapping("/{operation:suggestions|course-drafts}/{id}")
    public JsonNode update(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable String operation,
                           @PathVariable long id,@RequestBody JsonNode body) {
        boolean review=operation.equals("suggestions") || Arrays.asList("APPROVE","RETURN").contains(body.path("action").asText());
        auth.check(jwt,Long.toString(scope),review?LEAD_REVIEW:TEACHER_EDIT);
        JsonNode records=call(jwt,scope,operation,review,HttpMethod.GET,null);
        for(JsonNode record:records) {
            if(id==record.path("id").asLong() && visible(scope,record.path("publicationId").asLong(),sources(scope)))
                return call(jwt,scope,operation+"/"+id,review,HttpMethod.PUT,body);
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
