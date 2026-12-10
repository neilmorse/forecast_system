package com.yt.data.mapper;

import org.apache.ibatis.annotations.Arg;
import org.apache.ibatis.annotations.ConstructorArgs;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Optional;

@Mapper
public interface SourcePolicyMapper {
    // Called under the import scope lock only when the file policy has not been provisioned.
    @org.apache.ibatis.annotations.Insert("INSERT INTO scope_source_policy (scope_id,source_id,can_acquire,retain_fields,display_fields,model_fields) "
            + "SELECT #{scope},id,1,#{fields},#{fields},JSON_ARRAY('descriptionExcerpt','skillRequirements') "
            + "FROM source_channel WHERE name=#{channel}")
    int createFilePolicy(@Param("scope") long scope, @Param("channel") String channel, @Param("fields") String fields);

    // Implements: [REQ-01] [REQ-02] [INV-01] [AC-25]
    @Select("SELECT policy.source_id, policy.can_acquire, policy.retain_fields, policy.display_fields "
            + "FROM scope_source_policy policy JOIN source_channel source ON source.id = policy.source_id "
            + "WHERE policy.scope_id = #{scopeId} AND source.name = #{sourceChannel}")
    @ConstructorArgs({
            @Arg(column = "source_id", javaType = long.class),
            @Arg(column = "can_acquire", javaType = boolean.class),
            @Arg(column = "retain_fields", javaType = String.class),
            @Arg(column = "display_fields", javaType = String.class)
    })
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Optional<SourceUse> findSourceUse(@Param("scopeId") long scopeId, @Param("sourceChannel") String sourceChannel);

    @Select("SELECT source_id, can_acquire, retain_fields, display_fields FROM scope_source_policy "
            + "WHERE scope_id = #{scopeId} AND source_id = #{sourceId}")
    @ConstructorArgs({
            @Arg(column = "source_id", javaType = long.class),
            @Arg(column = "can_acquire", javaType = boolean.class),
            @Arg(column = "retain_fields", javaType = String.class),
            @Arg(column = "display_fields", javaType = String.class)
    })
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Optional<SourceUse> findSourceUseById(@Param("scopeId") long scopeId, @Param("sourceId") long sourceId);

    @Select("SELECT policy.source_id AS sourceId, source.name AS sourceChannel, policy.display_fields AS displayFields, "
            + "policy.retain_fields AS retainFields "
            + "FROM scope_source_policy policy JOIN source_channel source ON source.id = policy.source_id "
            + "WHERE policy.scope_id = #{scopeId}")
    List<DisplayPolicy> findDisplayPolicies(@Param("scopeId") long scopeId);

    @Select("SELECT policy.source_id AS sourceId,source.name AS sourceChannel, "
            + "(SELECT COALESCE(JSON_ARRAYAGG(allowed.field_code),JSON_ARRAY()) "
            + "FROM JSON_TABLE(policy.teaching_fields,'$[*]' COLUMNS(field_code VARCHAR(32) PATH '$')) allowed "
            + "WHERE allowed.field_code IN ('jobTitle','publishedOn','region','headcount','descriptionExcerpt','skillRequirements') "
            + "AND JSON_CONTAINS(policy.display_fields, JSON_QUOTE(allowed.field_code))) AS displayFields "
            + "FROM scope_source_policy policy JOIN source_channel source ON source.id=policy.source_id WHERE policy.scope_id=#{scopeId}")
    List<DisplayPolicy> teachingPolicies(@Param("scopeId") long scopeId);

    @Select("SELECT p.source_id sourceId,s.name sourceChannel,JSON_ARRAY('originalUrl') displayFields "
            +"FROM scope_source_policy p JOIN source_channel s ON s.id=p.source_id WHERE p.scope_id=#{scopeId} "
            +"AND p.lead_verify_original AND JSON_CONTAINS(p.display_fields,JSON_QUOTE('originalUrl'))")
    List<DisplayPolicy> verificationPolicies(@Param("scopeId") long scopeId);

    @Select("SELECT policy.source_id AS sourceId,source.name AS sourceChannel, "
            + "(SELECT COALESCE(JSON_ARRAYAGG(allowed.field_code),JSON_ARRAY()) "
            + "FROM JSON_TABLE(policy.model_fields,'$[*]' COLUMNS(field_code VARCHAR(32) PATH '$')) allowed "
            + "WHERE allowed.field_code IN ('jobTitle','publishedOn','region','headcount','descriptionExcerpt','skillRequirements') "
            + "AND JSON_CONTAINS(policy.display_fields, JSON_QUOTE(allowed.field_code))) AS displayFields "
            + "FROM scope_source_policy policy JOIN source_channel source ON source.id=policy.source_id WHERE policy.scope_id=#{scopeId}")
    List<DisplayPolicy> modelPolicies(@Param("scopeId") long scopeId);

    // Implements: [REQ-02] [INV-07] [AC-25]. Caller holds the transaction.
    @Select("SELECT scope_id FROM scope_control WHERE scope_id = #{scopeId} FOR UPDATE")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    Optional<Long> lockScope(@Param("scopeId") long scopeId);

    final class DisplayPolicy {
        public long sourceId;
        public String sourceChannel;
        public String displayFields;
        public String retainFields;
    }

    final class SourceUse {
        private final long sourceId;
        private final boolean canAcquire;
        private final String retainFields;
        private final String displayFields;

        public SourceUse(long sourceId, boolean canAcquire, String retainFields, String displayFields) {
            this.sourceId = sourceId;
            this.canAcquire = canAcquire;
            this.retainFields = retainFields;
            this.displayFields = displayFields;
        }

        public long getSourceId() {
            return sourceId;
        }

        public boolean canAcquire() {
            return canAcquire;
        }

        public String getRetainFields() {
            return retainFields;
        }

        public String getDisplayFields() {
            return displayFields;
        }
    }
}
