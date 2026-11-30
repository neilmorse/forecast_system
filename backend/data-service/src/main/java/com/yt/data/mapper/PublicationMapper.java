package com.yt.data.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Mapper
public interface PublicationMapper {
    String PUBLICATION_COLUMNS = "id, scope_id AS scopeId, company_name AS companyName, job_title AS jobTitle, "
            + "published_on AS publishedOn, headcount, region, education, experience, salary, "
            + "description_excerpt AS descriptionExcerpt, skill_requirements AS skillRequirements, "
            + "tool_requirements AS toolRequirements, engineering_capabilities AS engineeringCapabilities, "
            + "effective_at AS effectiveAt, record_version AS recordVersion, name_digest AS nameDigest";
    String EVIDENCE_COLUMNS = "id, scope_id AS scopeId, publication_id AS publicationId, source_id AS sourceId, "
            + "batch_id AS batchId, `row_number` AS rowNumber, obtained_at AS obtainedAt, "
            + "source_publication_number AS sourcePublicationNumber, original_url AS originalUrl, provenance";

    // Implements: [REQ-02] [INV-07] [AC-02] [AC-18]
    @Insert("INSERT INTO recruitment_publication (scope_id, company_name, job_title, published_on, headcount, "
            + "region, education, experience, salary, description_excerpt, skill_requirements, tool_requirements, "
            + "engineering_capabilities, effective_at, name_digest) VALUES (#{scopeId}, #{companyName}, #{jobTitle}, "
            + "#{publishedOn}, #{headcount}, #{region}, #{education}, #{experience}, #{salary}, #{descriptionExcerpt}, "
            + "#{skillRequirements}, #{toolRequirements}, #{engineeringCapabilities}, #{effectiveAt}, #{nameDigest})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertPublication(Publication publication);

    @Select("SELECT " + PUBLICATION_COLUMNS + " FROM recruitment_publication "
            + "WHERE scope_id = #{scopeId} AND id = #{publicationId}")
    Optional<Publication> findPublication(@Param("scopeId") long scopeId, @Param("publicationId") long publicationId);

    @Select("SELECT " + PUBLICATION_COLUMNS + " FROM recruitment_publication WHERE scope_id = #{scopeId}")
    List<Publication> findPublications(@Param("scopeId") long scopeId);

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

    final class Publication {
        public long id;
        public long scopeId;
        public String companyName;
        public String jobTitle;
        public LocalDate publishedOn;
        public String headcount;
        public String region;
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
