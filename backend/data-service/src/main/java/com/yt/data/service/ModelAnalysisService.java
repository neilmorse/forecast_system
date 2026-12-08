package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import org.springframework.http.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class ModelAnalysisService {
    private final AuthorizationClient auth;
    private final BusinessServiceClient client;
    private final PublicationMapper publications;
    private final PublicationQueryService projection;
    private final SourcePolicyMapper policies;
    private final ObjectMapper json;

    public ModelAnalysisService(AuthorizationClient auth,BusinessServiceClient client,PublicationMapper publications,
            PublicationQueryService projection,SourcePolicyMapper policies,ObjectMapper json) {
        this.auth=auth; this.client=client; this.publications=publications; this.projection=projection; this.policies=policies; this.json=json;
    }
    private String path(long scope,String operation,Jwt actor) {
        return "/internal/scopes/"+scope+"/"+operation+"?actor="+Long.parseLong(actor.getSubject());
    }
    public JsonNode config(Jwt jwt,long scope,HttpMethod method,JsonNode input) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.CONFIGURE_MODEL);
        return client.exchange("ai-service",path(scope,"model-config",jwt),method,input);
    }
    private JsonNode fields(long scope,long id) {
        Map<Long,SourcePolicyMapper.DisplayPolicy> allowed=policies.modelPolicies(scope).stream().collect(Collectors.toMap(p -> p.sourceId,p -> p));
        return publications.findPublication(scope,id).flatMap(row -> projection.project(row,allowed))
                .<JsonNode>map(row -> json.valueToTree(row.fields)).orElse(null);
    }
    public JsonNode run(Jwt jwt,long scope,JsonNode input) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        long id;
        UUID request;
        try { id=Long.parseLong(input.path("publicationId").asText()); request=UUID.fromString(input.path("requestId").asText()); }
        catch(IllegalArgumentException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        JsonNode approved=fields(scope,id);
        if (approved==null || approved.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"该发布无获准模型输入");
        ObjectNode body=json.createObjectNode().put("requestId",request.toString()).put("publicationId",Long.toString(id));
        body.set("fields",approved);
        body.put("publicationVersion", Long.toString(publications.findPublication(scope,id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)).recordVersion));
        JsonNode response=client.exchange("ai-service",path(scope,"analysis-tasks",jwt),HttpMethod.POST,body);
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        if (!approved.equals(fields(scope,id))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return response;
    }
    public JsonNode history(Jwt jwt,long scope) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        JsonNode tasks=client.exchange("ai-service",path(scope,"analysis-tasks",jwt),HttpMethod.GET,null);
        ArrayNode visible=json.createArrayNode();
        for(JsonNode task:tasks) {
            if(task.path("fields").equals(fields(scope,task.path("publicationId").asLong()))) visible.add(task);
        }
        return visible;
    }
}
