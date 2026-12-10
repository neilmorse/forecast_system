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

    private boolean accessible(JsonNode record,String operation,long scope,Map<Long,SourcePolicyMapper.DisplayPolicy> allowed) {
        if (operation.equals("course-drafts") && record.path("suggestionId").isNull() && record.path("publicationId").isNull()) return true;
        return visible(scope,record.path("publicationId").asLong(),allowed);
    }

    @GetMapping("/{operation:suggestions|course-drafts|courses}")
    public JsonNode read(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,@PathVariable String operation) {
        boolean lead=lead(jwt,scope);
        JsonNode records=call(jwt,scope,operation,lead,HttpMethod.GET,null);
        if(operation.equals("courses")) return records;
        Map<Long,SourcePolicyMapper.DisplayPolicy> allowed=sources(scope);
        ArrayNode result=json.createArrayNode();
        for(JsonNode record:records) if(accessible(record,operation,scope,allowed)) result.add(record);
        return result;
    }

    @GetMapping("/course-audit")
    public JsonNode audit(@AuthenticationPrincipal Jwt jwt,@PathVariable long scope,
                          @RequestParam(defaultValue="9223372036854775807") long beforeId) {
        auth.check(jwt,Long.toString(scope),READ_AUDIT);
        return client.exchange("curriculum-service","/internal/scopes/"+scope+"/course-audit?beforeId="+beforeId,HttpMethod.GET,null);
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
            if(id==record.path("id").asLong() && accessible(record,operation,scope,sources(scope)))
                return call(jwt,scope,operation+"/"+id,review,HttpMethod.PUT,body);
        }
        throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
}
