package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.security.AuthorizationClient;
import com.yt.data.security.BusinessServiceClient;
import org.springframework.http.*;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@Service
public class ModelAnalysisService {
    public static final String NO_MODEL_INPUT = "该发布无获准模型输入";
    private final AuthorizationClient auth;
    private final BusinessServiceClient client;
    private final PublicationQueryService projection;
    private final ObjectMapper json;
    private final SkillCandidates candidates;

    public ModelAnalysisService(AuthorizationClient auth,BusinessServiceClient client,
            PublicationQueryService projection,ObjectMapper json,SkillCandidates candidates) {
        this.auth=auth; this.client=client; this.projection=projection; this.json=json; this.candidates=candidates;
    }
    private String path(long scope,String operation,Jwt actor) {
        return "/internal/scopes/"+scope+"/"+operation+"?actor="+Long.parseLong(actor.getSubject());
    }
    public JsonNode config(Jwt jwt,long scope,HttpMethod method,JsonNode input) {
        return manage(jwt,scope,"model-config",method,input);
    }
    public JsonNode audit(Jwt jwt,long scope,long beforeId) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.READ_AUDIT);
        return client.exchange("ai-service",path(scope,"model-audit",jwt)+"&beforeId="+beforeId,HttpMethod.GET,null);
    }
    public JsonNode manage(Jwt jwt,long scope,String resource,HttpMethod method,JsonNode input) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.CONFIGURE_MODEL);
        return client.exchange("ai-service",path(scope,resource,jwt),method,input);
    }
    public JsonNode run(Jwt jwt,long scope,JsonNode input) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        long id;
        UUID request;
        try { id=Long.parseLong(input.path("publicationId").asText()); request=UUID.fromString(input.path("requestId").asText()); }
        catch(IllegalArgumentException invalid) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        PublicationQueryService.PublicationProjection snapshot=projection.modelEvidence(scope,id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,NO_MODEL_INPUT));
        JsonNode approved=json.valueToTree(snapshot.fields);
        if (approved.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN,NO_MODEL_INPUT);
        ObjectNode body=json.createObjectNode().put("requestId",request.toString()).put("publicationId",Long.toString(id));
        if ("batchImport".equals(input.path("purpose").asText())) body.put("purpose", "batchImport");
        body.set("fields",approved);
        body.put("publicationVersion", Long.toString(snapshot.version));
        JsonNode response=client.exchange("ai-service",path(scope,"analysis-tasks",jwt),HttpMethod.POST,body);
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        PublicationQueryService.PublicationProjection current=projection.modelEvidence(scope,id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        if (current.version!=snapshot.version) throw new ResponseStatusException(HttpStatus.CONFLICT,"发布版本已变更");
        if (!snapshot.fields.equals(current.fields)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if ("SUCCEEDED".equals(response.path("status").asText()))
            candidates.record(scope,id,body.path("publicationVersion").asLong(),response.path("candidates"),approved);
        return response;
    }
    public JsonNode batchResult(Jwt jwt, long scope, UUID requestId) {
        auth.check(jwt, Long.toString(scope), AuthorizationClient.Action.QUERY_RESULT);
        JsonNode tasks = client.exchange("ai-service", path(scope, "analysis-tasks", jwt) + "&requestId=" + requestId, HttpMethod.GET, null);
        ArrayNode visible = json.createArrayNode();
        for (JsonNode task : tasks) {
            long id = task.path("publicationId").asLong();
            JsonNode approved = projection.modelEvidence(scope, id).map(row -> (JsonNode) json.valueToTree(row.fields)).orElse(null);
            if (task.path("fields").equals(approved)) visible.add(task);
        }
        return visible;
    }

    public JsonNode history(Jwt jwt,long scope,Long publicationId,long beforeId) {
        auth.check(jwt,Long.toString(scope),AuthorizationClient.Action.QUERY_RESULT);
        if (beforeId < 1 || publicationId != null && publicationId < 1)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        ArrayNode visible=json.createArrayNode();
        Map<Long,Optional<JsonNode>> approved=new HashMap<>();
        while (visible.size()<100) {
            String query=path(scope,"analysis-tasks",jwt)+"&beforeId="+beforeId
                    +(publicationId==null?"":"&publicationId="+publicationId);
            JsonNode tasks=client.exchange("ai-service",query,HttpMethod.GET,null);
            if (!tasks.isArray()) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"任务历史响应无效");
            for (JsonNode task:tasks) {
                long id=task.path("publicationId").asLong();
                Optional<JsonNode> allowed=approved.computeIfAbsent(id,key->projection.modelEvidence(scope,key).map(row->json.valueToTree(row.fields)));
                if (allowed.isPresent() && task.path("fields").equals(allowed.get())) visible.add(task);
                if (visible.size()==100) break;
            }
            if (tasks.size()<100) break;
            long oldest=tasks.get(tasks.size()-1).path("id").asLong();
            if (oldest<=0 || oldest>=beforeId) throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"任务历史游标无效");
            beforeId=oldest;
        }
        return visible;
    }
}
