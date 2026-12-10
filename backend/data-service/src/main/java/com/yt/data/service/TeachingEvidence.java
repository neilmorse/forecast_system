package com.yt.data.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.mapper.SourcePolicyMapper;
import com.yt.data.mapper.SourcePolicyMapper.DisplayPolicy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class TeachingEvidence {
    private final PublicationQueryService projection;
    private final PublicationMapper publications;
    private final SourcePolicyMapper policies;
    private final ObjectMapper json;
    public TeachingEvidence(PublicationQueryService projection,PublicationMapper publications,SourcePolicyMapper policies,ObjectMapper json) {
        this.projection=projection;this.publications=publications;this.policies=policies;this.json=json;
    }
    static boolean hasContext(Map<String,String> fields) {
        return Arrays.asList("skillRequirements","descriptionExcerpt").stream()
                .map(fields::get).anyMatch(value->value!=null && !value.trim().isEmpty());
    }
    private Map<Long,DisplayPolicy> bySource(List<DisplayPolicy> rows) {
        return rows.stream().collect(Collectors.toMap(p->p.sourceId,p->p));
    }
    @Transactional(readOnly=true)
    public ObjectNode read(long scope,long id,boolean lead,boolean forModel) {
        PublicationMapper.Publication publication=publications.findPublication(scope,id).orElseThrow(TeachingEvidence::missing);
        Map<Long,DisplayPolicy> teaching=bySource(policies.teachingPolicies(scope));
        if (forModel) {
            Map<Long,DisplayPolicy> model=bySource(policies.modelPolicies(scope));
            for (DisplayPolicy p:teaching.values()) {
                DisplayPolicy approved=model.get(p.sourceId);
                try {
                    Set<String> fields=new TreeSet<>(Arrays.asList(json.readValue(p.displayFields,String[].class)));
                    fields.retainAll(approved==null?Collections.emptyList():Arrays.asList(json.readValue(approved.displayFields,String[].class)));
                    p.displayFields=json.writeValueAsString(fields);
                } catch(com.fasterxml.jackson.core.JsonProcessingException e) {throw new IllegalStateException("来源字段授权无效",e);}
            }
        }
        PublicationQueryService.PublicationProjection item=projection.project(publication,teaching).orElseThrow(TeachingEvidence::missing);
        ObjectNode result=json.createObjectNode().put("publicationVersion",Long.toString(publication.recordVersion)).put("hasContext",hasContext(item.fields));
        result.set("fields",json.valueToTree(item.fields));
        if (lead && !forModel) {
            com.fasterxml.jackson.databind.node.ArrayNode urls=result.putArray("originalUrls");
            projection.project(publication,bySource(policies.verificationPolicies(scope))).ifPresent(p->p.sources.stream()
                    .map(s->s.get("originalUrl")).filter(Objects::nonNull).filter(s->s.matches("(?i)^https?://[^\\s]+$")).distinct().forEach(urls::add));
        }
        return result;
    }
    private static ResponseStatusException missing() {return new ResponseStatusException(HttpStatus.NOT_FOUND,"该岗位没有获准的依据");}
}
