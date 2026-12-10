package com.yt.data.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.yt.data.mapper.PublicationMapper;
import com.yt.data.security.AuthorizationClient;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import static com.yt.data.security.AuthorizationClient.Action.QUERY_RESULT;

@Service
public class SkillCandidates {
    private final JdbcTemplate db;
    private final AuthorizationClient auth;
    private final PublicationQueryService publications;
    private final PublicationMapper records;
    private static final String SELECT="SELECT CAST(c.id AS CHAR) id,CAST(c.publication_id AS CHAR) publicationId,"
            +"c.field_code fieldCode,c.term,c.evidence FROM skill_candidate c JOIN recruitment_publication p "
            +"ON p.scope_id=c.scope_id AND p.id=c.publication_id AND p.record_version=c.record_version WHERE c.scope_id=? AND c.canonical_label IS NULL";
    public SkillCandidates(JdbcTemplate db, AuthorizationClient auth, PublicationQueryService publications,PublicationMapper records) {
        this.db=db; this.auth=auth; this.publications=publications; this.records=records;
    }
    private boolean visible(long scope,long id,String field,String evidence) {
        return records.findPublication(scope,id).flatMap(p->publications.project(p,publications.policies(scope)))
                .map(p->p.fields.get(field)).filter(text->text.contains(evidence)).isPresent();
    }
    private boolean known(long scope,String term) {
        List<Map<String,Object>> examples=db.queryForList("SELECT c.publication_id id,'skillRequirements' fieldCode FROM publication_classification c "
                +"JOIN recruitment_publication p ON p.id=c.publication_id AND p.scope_id=c.scope_id AND p.record_version=c.record_version "
                +"WHERE c.scope_id=? AND c.kind='SKILL' AND c.label=? UNION SELECT c.publication_id,c.field_code FROM skill_candidate c "
                +"JOIN recruitment_publication p ON p.id=c.publication_id AND p.scope_id=c.scope_id AND p.record_version=c.record_version "
                +"WHERE c.scope_id=? AND c.canonical_label=?",scope,term,scope,term);
        return examples.stream().anyMatch(r->visible(scope,((Number)r.get("id")).longValue(),(String)r.get("fieldCode"),""));
    }
    @Transactional
    public void record(long scope,long publication,long version,JsonNode extracted,JsonNode approved) {
        if (!extracted.isArray()) return;
        for (JsonNode item:extracted) {
            String field=item.path("field").asText(),term=item.path("term").asText(),quote=item.path("quote").asText();
            if (term.trim().isEmpty() || !quote.contains(term) || !approved.path(field).asText("").contains(quote))
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"抽取依据与输入不符");
            String label=item.path("certain").asBoolean() && known(scope,term)?term:null;
            db.update("INSERT INTO skill_candidate(scope_id,publication_id,record_version,field_code,term,evidence,evidence_digest,canonical_label) "
                    +"SELECT scope_id,id,record_version,?,?,?,UNHEX(SHA2(?,256)),? FROM recruitment_publication WHERE scope_id=? AND id=? AND record_version=? "
                    +"ON DUPLICATE KEY UPDATE id=skill_candidate.id",field,term,quote,quote,label,scope,publication,version);
        }
    }
    private boolean visible(long scope,Map<String,Object> row) {
        return visible(scope,Long.parseLong((String)row.get("publicationId")),(String)row.get("fieldCode"),(String)row.get("evidence"));
    }
    @Transactional(readOnly=true)
    public List<Map<String,Object>> pending(Jwt jwt,long scope) {
        auth.check(jwt,Long.toString(scope),QUERY_RESULT);
        List<Map<String,Object>> rows=db.queryForList(SELECT+" ORDER BY c.id",scope);
        rows.removeIf(row->!visible(scope,row));
        return rows;
    }
    @Transactional
    public void confirm(Jwt jwt,long scope,JsonNode input) {
        auth.check(jwt,Long.toString(scope),QUERY_RESULT);
        String label=input.path("label").asText("").trim();
        JsonNode ids=input.path("ids");
        if (label.isEmpty() || label.length()>191 || !ids.isArray() || ids.size()==0 || ids.size()>100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        SortedSet<Long> selected=new TreeSet<>();
        for (JsonNode id:ids) {
            try { selected.add(Long.parseLong(id.asText())); }
            catch (NumberFormatException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST); }
        }
        for (long id:selected) {
            List<Map<String,Object>> rows=db.queryForList(SELECT+" AND c.id=? FOR UPDATE",scope,id);
            if (rows.isEmpty() || !visible(scope,rows.get(0))) throw new ResponseStatusException(HttpStatus.CONFLICT,"候选或可见依据已变更");
            db.update("UPDATE skill_candidate SET canonical_label=?,reviewed_by=? WHERE scope_id=? AND id=?",label,jwt.getSubject(),scope,id);
            db.update("INSERT INTO business_audit(scope_id,actor_id,action,entity_id,version,occurred_at,detail) VALUES (?,?,'SKILL_CONFIRM',?,1,UTC_TIMESTAMP(6),JSON_OBJECT('label',?))",
                    scope,jwt.getSubject(),id,label);
        }
    }
}
