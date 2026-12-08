USE user_db;
ALTER TABLE user_account ADD COLUMN access_version BIGINT NOT NULL DEFAULT 1 INVISIBLE;

CREATE TABLE access_audit (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scope_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    target_id BIGINT NOT NULL,
    version BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    previous_grant JSON NOT NULL,
    effective_grant JSON NOT NULL,
    KEY ix_access_audit_scope (scope_id,id)
) ENGINE=InnoDB;
