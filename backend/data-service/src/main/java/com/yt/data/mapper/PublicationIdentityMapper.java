package com.yt.data.mapper;

import com.yt.data.mapper.PublicationMapper.Evidence;
import com.yt.data.mapper.PublicationMapper.Publication;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Optional;

@Mapper
public interface PublicationIdentityMapper {
    String SOURCE_NUMBER = "SOURCE_NUMBER";
    String ORIGINAL_URL = "ORIGINAL_URL";

    // Implements: [REQ-02] [AC-19] [INV-03]. The caller holds the scope lock and verifies retention.
    @Insert("INSERT INTO publication_identifier (scope_id, kind, identifier_digest, publication_id, evidence_id) "
            + "VALUES (#{scopeId}, #{kind}, #{digest}, #{publicationId}, #{evidenceId})")
    int insertIdentifier(@Param("scopeId") long scopeId, @Param("kind") String kind,
                         @Param("digest") byte[] digest, @Param("publicationId") long publicationId,
                         @Param("evidenceId") long evidenceId);

    @Select("SELECT " + PublicationMapper.EVIDENCE_COLUMNS + " FROM publication_source evidence "
            + "WHERE scope_id = #{scopeId} AND id = (SELECT evidence_id FROM publication_identifier "
            + "WHERE scope_id = #{scopeId} AND kind = #{kind} AND identifier_digest = #{digest}) "
            + "AND EXISTS (SELECT 1 FROM import_batch batch WHERE batch.scope_id = evidence.scope_id "
            + "AND batch.id = evidence.batch_id AND batch.status = 'COMMITTED')")
    Optional<Evidence> findIdentifier(@Param("scopeId") long scopeId, @Param("kind") String kind,
                                      @Param("digest") byte[] digest);

    // Implements: [AC-19] [INV-03]. M1 committed evidence can predate the identifier table.
    @Select("SELECT " + PublicationMapper.EVIDENCE_COLUMNS + " FROM publication_source evidence "
            + "WHERE scope_id = #{scopeId} AND EXISTS (SELECT 1 FROM import_batch batch "
            + "WHERE batch.scope_id=evidence.scope_id AND batch.id=evidence.batch_id AND batch.status='COMMITTED') "
            + "AND ((evidence.source_publication_number IS NOT NULL AND NOT EXISTS (SELECT 1 FROM publication_identifier i "
            + "WHERE i.scope_id=evidence.scope_id AND i.publication_id=evidence.publication_id AND i.evidence_id=evidence.id "
            + "AND i.kind='SOURCE_NUMBER')) OR (evidence.original_url IS NOT NULL AND NOT EXISTS (SELECT 1 FROM publication_identifier i "
            + "WHERE i.scope_id=evidence.scope_id AND i.publication_id=evidence.publication_id AND i.evidence_id=evidence.id "
            + "AND i.kind='ORIGINAL_URL'))) ORDER BY id")
    List<Evidence> findUnboundEvidence(@Param("scopeId") long scopeId);

    // Implements: [AC-20] [AC-23]. The caller checks full names and visibility after the digest lookup.
    @Select("SELECT " + PublicationMapper.PUBLICATION_COLUMNS + " FROM recruitment_publication "
            + "WHERE scope_id = #{scopeId} AND name_digest = #{digest} ORDER BY id")
    List<Publication> findNameCandidates(@Param("scopeId") long scopeId, @Param("digest") byte[] digest);
}
