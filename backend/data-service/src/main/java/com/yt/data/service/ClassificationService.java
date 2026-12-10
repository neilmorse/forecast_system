package com.yt.data.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yt.data.mapper.PublicationMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@Service
public class ClassificationService {
    private final PublicationQueryService publications;
    private final PublicationMapper labels;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public ClassificationService(PublicationQueryService publications, PublicationMapper labels, JdbcTemplate jdbc, ObjectMapper json) {
        this.publications = publications;
        this.labels = labels;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional(readOnly = true)
    public Review read(Jwt jwt,long scope,long id) {
        PublicationQueryService.PublicationProjection evidence = publications.detail(jwt,scope,id);
        Review review = jdbc.queryForObject("SELECT record_version,classification_version FROM recruitment_publication WHERE scope_id=? AND id=?", (row,n) -> {
            Review r = new Review();
            r.publicationVersion = row.getString(1);
            r.version = row.getString(2);
            return r;
        },scope,id);
        for (PublicationMapper.Classification label : labels.classifications(scope,Collections.singletonList(id))) {
            if (("AI_REQUIRED".equals(label.kind) || "AI_ABSENT".equals(label.kind)) && evidence.fields.get(label.label) != null) {
                review.collaboration=label.kind;
                review.collaborationField=label.label;
            }
            if ("JOB_FAMILY".equals(label.kind) && evidence.fields.get("jobTitle") != null) review.jobFamily=label.label;
            if ("SKILL".equals(label.kind) && evidence.fields.get("skillRequirements") != null) review.skills.add(label.label);
        }
        return review;
    }

    @Transactional
    public Review save(Jwt jwt,long scope,long id,Review change) throws JsonProcessingException {
        PublicationQueryService.PublicationProjection evidence = publications.detail(jwt,scope,id);
        if (change.skills == null || change.skills.stream().anyMatch(label -> !valid(label)) || change.jobFamily != null && !valid(change.jobFamily))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if ((!change.skills.isEmpty() && evidence.fields.get("skillRequirements")==null) ||
                (change.jobFamily != null && evidence.fields.get("jobTitle")==null)) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (change.collaboration!=null && !"UNVERIFIED".equals(change.collaboration)) {
            if (!Arrays.asList("AI_REQUIRED","AI_ABSENT").contains(change.collaboration)
                    || !Arrays.asList("descriptionExcerpt","skillRequirements","toolRequirements","engineeringCapabilities").contains(change.collaborationField))
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
            if (evidence.fields.getOrDefault(change.collaborationField,"").trim().isEmpty())
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"协作判定缺少获准岗位依据");
        }
        int changed = jdbc.update("UPDATE recruitment_publication SET classification_version=classification_version+1 "
                + "WHERE scope_id=? AND id=? AND CAST(record_version AS CHAR)=? AND CAST(classification_version AS CHAR)=?",
                scope,id,change.publicationVersion,change.version);
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        jdbc.update("DELETE FROM publication_classification WHERE scope_id=? AND publication_id=? AND record_version=? AND kind IN ('JOB_FAMILY','SKILL')",scope,id,change.publicationVersion);
        if (change.collaboration!=null) {
            jdbc.update("DELETE FROM publication_classification WHERE scope_id=? AND publication_id=? AND record_version=? AND kind IN ('AI_REQUIRED','AI_ABSENT')",
                    scope,id,change.publicationVersion);
            if (!"UNVERIFIED".equals(change.collaboration))
                insert(scope,id,change.publicationVersion,change.collaboration,change.collaborationField,jwt.getSubject());
        }
        if (change.jobFamily!=null) insert(scope,id,change.publicationVersion,"JOB_FAMILY",change.jobFamily,jwt.getSubject());
        for (String skill : change.skills) insert(scope,id,change.publicationVersion,"SKILL",skill,jwt.getSubject());
        jdbc.update("INSERT INTO business_audit(scope_id,actor_id,action,entity_id,version,occurred_at,detail) VALUES (?,?,'CLASSIFICATION',?,?,UTC_TIMESTAMP(6),?)",
                scope,jwt.getSubject(),id,Long.parseLong(change.version)+1,json.writeValueAsString(change));
        return read(jwt,scope,id);
    }

    private void insert(long scope,long id,String version,String kind,String label,String actor) {
        jdbc.update("INSERT INTO publication_classification(scope_id,publication_id,record_version,kind,label,reviewed_by,reviewed_at) VALUES (?,?,?,?,?,?,UTC_TIMESTAMP(6))",
                scope,id,version,kind,label,actor);
    }
    private boolean valid(String label) { return label!=null && !label.trim().isEmpty() && label.length()<=191; }

    public static final class Review {
        public String version,publicationVersion,jobFamily,collaboration,collaborationField;
        public Set<String> skills = new TreeSet<>();
    }
}
