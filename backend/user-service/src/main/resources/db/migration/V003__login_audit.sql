USE user_db;
CREATE TABLE login_audit (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    scope_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    outcome VARCHAR(8) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    KEY ix_login_scope (scope_id,id)
) ENGINE=InnoDB;
