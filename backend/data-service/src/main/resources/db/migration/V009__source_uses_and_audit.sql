USE data_db;
ALTER TABLE scope_source_policy
    ADD model_fields JSON NOT NULL DEFAULT (JSON_ARRAY()) INVISIBLE,
    ADD policy_version BIGINT NOT NULL DEFAULT 1 INVISIBLE,
    ADD CHECK (JSON_TYPE(model_fields)='ARRAY');
CREATE TABLE business_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    entity_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    detail JSON NOT NULL,
    KEY ix_business_audit_scope (scope_id,id)
) ENGINE=InnoDB;

ALTER TABLE recruitment_publication ADD classification_version BIGINT NOT NULL DEFAULT 1 INVISIBLE;
