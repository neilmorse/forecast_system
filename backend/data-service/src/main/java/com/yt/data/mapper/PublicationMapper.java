package com.yt.data.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Mapper
public interface PublicationMapper {
    @Select("SELECT d.label,a.term FROM skill_dictionary_alias a JOIN skill_dictionary d ON d.id=a.tag_id AND d.scope_id=a.scope_id WHERE a.scope_id=#{scopeId}")
    List<Map<String,String>> dictionaryTerms(@Param("scopeId") long scopeId);

    String PUBLICATION_COLUMNS = "id, scope_id AS scopeId, company_name AS companyName, job_title AS jobTitle, "
            + "published_on AS publishedOn, headcount, region, work_city AS workCity, industry_category AS industryCategory, education, experience, salary, "
            + "description_excerpt AS descriptionExcerpt, skill_requirements AS skillRequirements, "
            + "tool_requirements AS toolRequirements, engineering_capabilities AS engineeringCapabilities, "
            + "effective_at AS effectiveAt, record_version AS recordVersion, name_digest AS nameDigest";
    String EVIDENCE_COLUMNS = "id, scope_id AS scopeId, publication_id AS publicationId, source_id AS sourceId, "
            + "batch_id AS batchId, `row_number` AS rowNumber, obtained_at AS obtainedAt, "
            + "source_publication_number AS sourcePublicationNumber, original_url AS originalUrl, provenance";

    // Implements: [REQ-02] [INV-07] [AC-02] [AC-18] [AC-29]
    @Insert("INSERT INTO recruitment_publication (scope_id, company_name, job_title, published_on, headcount, "
            + "region, work_city, industry_category, education, experience, salary, description_excerpt, skill_requirements, tool_requirements, "
            + "engineering_capabilities, effective_at, name_digest) VALUES (#{scopeId}, #{companyName}, #{jobTitle}, "
            + "#{publishedOn}, #{headcount}, #{region}, #{workCity}, #{industryCategory}, #{education}, #{experience}, #{salary}, #{descriptionExcerpt}, "
            + "#{skillRequirements}, #{toolRequirements}, #{engineeringCapabilities}, #{effectiveAt}, #{nameDigest})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertPublication(Publication publication);

    // Implements: [AC-21]. Only fields bound to a confirmation enter the UPDATE statement.
    @Update({"<script>UPDATE recruitment_publication <set>",
            "<if test='changes.containsKey(&quot;companyName&quot;)'>company_name=#{changes.companyName},</if>",
            "<if test='changes.containsKey(&quot;jobTitle&quot;)'>job_title=#{changes.jobTitle},</if>",
            "<if test='changes.containsKey(&quot;publishedOn&quot;)'>published_on=#{changes.publishedOn},</if>",
            "<if test='changes.containsKey(&quot;headcount&quot;)'>headcount=#{changes.headcount},</if>",
            "<if test='changes.containsKey(&quot;region&quot;)'>region=#{changes.region},</if>",
            "<if test='changes.containsKey(&quot;workCity&quot;)'>work_city=#{changes.workCity},</if>",
            "<if test='changes.containsKey(&quot;industryCategory&quot;)'>industry_category=#{changes.industryCategory},</if>",
            "<if test='changes.containsKey(&quot;education&quot;)'>education=#{changes.education},</if>",
            "<if test='changes.containsKey(&quot;experience&quot;)'>experience=#{changes.experience},</if>",
            "<if test='changes.containsKey(&quot;salary&quot;)'>salary=#{changes.salary},</if>",
            "<if test='changes.containsKey(&quot;descriptionExcerpt&quot;)'>description_excerpt=#{changes.descriptionExcerpt},</if>",
            "<if test='changes.containsKey(&quot;skillRequirements&quot;)'>skill_requirements=#{changes.skillRequirements},</if>",
            "<if test='changes.containsKey(&quot;toolRequirements&quot;)'>tool_requirements=#{changes.toolRequirements},</if>",
            "<if test='changes.containsKey(&quot;engineeringCapabilities&quot;)'>engineering_capabilities=#{changes.engineeringCapabilities},</if>",
            "<if test='nameDigest != null'>name_digest=#{nameDigest},</if>",
            "</set> WHERE scope_id=#{scopeId} AND id=#{publicationId}</script>"})
    int updateFields(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId,
                     @Param("changes") Map<String, String> changes, @Param("nameDigest") byte[] nameDigest);

    @Update("UPDATE recruitment_publication SET record_version=record_version+1 WHERE scope_id=#{scopeId} AND id=#{publicationId}")
    int incrementVersion(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    @Select("SELECT " + PUBLICATION_COLUMNS + " FROM recruitment_publication "
            + "WHERE scope_id = #{scopeId} AND id = #{publicationId}")
    Optional<Publication> findPublication(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    @Select("SELECT " + PUBLICATION_COLUMNS + " FROM recruitment_publication WHERE scope_id = #{scopeId}")
    List<Publication> findPublications(@Param("scopeId") long scopeId);

    long countVisible(@Param("scopeId") long scopeId);

    List<Long> findVisibleIds(@Param("scopeId") long scopeId, @Param("offset") long offset, @Param("size") int size);

    String PAGE_IDS = "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>";

    @Select("<script>SELECT e.id FROM publication_source e "
            + "JOIN import_batch b ON b.scope_id=e.scope_id AND b.id=e.batch_id "
            + "JOIN acceptance_import_file sample ON sample.file_digest=b.file_digest "
            + "WHERE e.scope_id=#{scopeId} AND e.publication_id IN " + PAGE_IDS + "</script>")
    java.util.Set<Long> findAcceptanceEvidenceIds(@Param("scopeId") long scopeId, @Param("ids") List<Long> ids);

    @Select("<script>SELECT labels.publicationId,labels.kind,COALESCE(d.label,labels.label) label,labels.fieldCode FROM (SELECT c.publication_id AS publicationId,c.kind,c.label,NULL AS fieldCode FROM publication_classification c "
            + "JOIN recruitment_publication p ON p.scope_id=c.scope_id AND p.id=c.publication_id AND p.record_version=c.record_version "
            + "WHERE c.scope_id=#{scopeId} AND c.publication_id IN " + PAGE_IDS
            + " UNION ALL SELECT c.publication_id,'EXTRACTED_SKILL',c.canonical_label,c.field_code FROM skill_candidate c JOIN recruitment_publication p "
            + "ON p.scope_id=c.scope_id AND p.id=c.publication_id AND p.record_version=c.record_version WHERE c.scope_id=#{scopeId} "
            + "AND c.canonical_label IS NOT NULL AND c.publication_id IN "+PAGE_IDS+") labels LEFT JOIN skill_dictionary_alias a ON a.scope_id=#{scopeId} AND a.term=labels.label AND labels.kind IN ('SKILL','EXTRACTED_SKILL') LEFT JOIN skill_dictionary d ON d.id=a.tag_id ORDER BY label</script>")
    List<Classification> classifications(@Param("scopeId") long scopeId, @Param("ids") List<Long> ids);

    final class Classification {
        public long publicationId;
        public String kind;
        public String fieldCode;
        public String label;
    }

    @Select("<script>SELECT " + PUBLICATION_COLUMNS + " FROM recruitment_publication "
            + "WHERE scope_id=#{scopeId} AND id IN " + PAGE_IDS + " ORDER BY effective_at DESC, id DESC</script>")
    List<Publication> findPagePublications(@Param("scopeId") long scopeId, @Param("ids") List<Long> ids);

    @Select("<script>SELECT " + EVIDENCE_COLUMNS + " FROM publication_source evidence "
            + "WHERE scope_id=#{scopeId} AND publication_id IN " + PAGE_IDS
            + " AND EXISTS (SELECT 1 FROM import_batch batch WHERE batch.scope_id=evidence.scope_id "
            + "AND batch.id=evidence.batch_id AND batch.status='COMMITTED') ORDER BY publication_id,id</script>")
    List<Evidence> findPageEvidence(@Param("scopeId") long scopeId, @Param("ids") List<Long> ids);

    @Select("<script>SELECT publication_id AS publicationId, field_code AS field, evidence_id AS evidenceId "
            + "FROM publication_field_source WHERE scope_id=#{scopeId} AND publication_id IN " + PAGE_IDS + "</script>")
    List<FieldSource> findPageFieldSources(@Param("scopeId") long scopeId, @Param("ids") List<Long> ids);

    @Insert("INSERT INTO publication_source (scope_id, publication_id, source_id, batch_id, `row_number`, "
            + "obtained_at, source_publication_number, original_url, provenance) "
            + "SELECT scope_id, #{publicationId}, source_id, batch_id, `row_number`, obtained_at, "
            + "source_publication_number, original_url, provenance FROM import_row "
            + "WHERE scope_id = #{scopeId} AND batch_id = #{batchId} AND `row_number` = #{rowNumber}")
    int insertEvidence(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId,
                       @Param("batchId") long batchId, @Param("rowNumber") int rowNumber);

    @Select("SELECT " + EVIDENCE_COLUMNS + " FROM publication_source "
            + "WHERE scope_id = #{scopeId} AND publication_id = #{publicationId} ORDER BY id")
    List<Evidence> findEvidenceByPublication(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    // Implements: [REQ-02] [INV-07] [AC-02]. A saved preview cannot make evidence public.
    @Select("SELECT " + EVIDENCE_COLUMNS + " FROM publication_source evidence "
            + "WHERE scope_id = #{scopeId} AND publication_id = #{publicationId} AND EXISTS "
            + "(SELECT 1 FROM import_batch batch WHERE batch.scope_id = evidence.scope_id "
            + "AND batch.id = evidence.batch_id AND batch.status = 'COMMITTED') ORDER BY id")
    List<Evidence> findEffectiveEvidence(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    @Select("SELECT " + EVIDENCE_COLUMNS + " FROM publication_source "
            + "WHERE scope_id = #{scopeId} AND batch_id = #{batchId} ORDER BY `row_number`")
    List<Evidence> findEvidenceByBatch(@Param("scopeId") long scopeId, @Param("batchId") long batchId);

    @Select("SELECT publication_id AS publicationId, field_code AS field, evidence_id AS evidenceId FROM publication_field_source "
            + "WHERE scope_id=#{scopeId} AND publication_id=#{publicationId}")
    List<FieldSource> findFieldSources(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    @Insert("INSERT INTO publication_field_source (scope_id, publication_id, field_code, evidence_id) "
            + "VALUES (#{scopeId}, #{publicationId}, #{field}, #{evidenceId}) ON DUPLICATE KEY UPDATE evidence_id=#{evidenceId}")
    int saveFieldSource(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId,
                        @Param("field") String field, @Param("evidenceId") long evidenceId);

    final class FieldSource {
        public long publicationId;
        public String field;
        public long evidenceId;
    }

    final class Publication {
        public long id;
        public long scopeId;
        public String companyName;
        public String jobTitle;
        public LocalDate publishedOn;
        public String headcount;
        public String region;
        public String workCity;
        public String industryCategory;
        public String education;
        public String experience;
        public String salary;
        public String descriptionExcerpt;
        public String skillRequirements;
        public String toolRequirements;
        public String engineeringCapabilities;
        public LocalDateTime effectiveAt;
        public long recordVersion;
        public byte[] nameDigest;
    }

    final class Evidence {
        public long id;
        public long scopeId;
        public long publicationId;
        public long sourceId;
        public long batchId;
        public int rowNumber;
        public LocalDateTime obtainedAt;
        public String sourcePublicationNumber;
        public String originalUrl;
        public String provenance;
    }
}
