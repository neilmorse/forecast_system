USE ai_db;
CREATE TABLE model_connection (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, model VARCHAR(150) NOT NULL, provider VARCHAR(80) NOT NULL,
 endpoint VARCHAR(255) NOT NULL, secret_value BLOB, enabled BOOLEAN NOT NULL, notes VARCHAR(1000) NOT NULL,
 monthly_quota BIGINT NOT NULL DEFAULT 0,warning_percent INT NOT NULL DEFAULT 80,
 version BIGINT NOT NULL DEFAULT 1, UNIQUE KEY uk_connection(scope_id,endpoint,model)
) ENGINE=InnoDB;
CREATE TABLE model_route (
 scope_id BIGINT PRIMARY KEY, primary_id BIGINT, backup_id BIGINT, enabled BOOLEAN NOT NULL DEFAULT FALSE,
 threshold_count INT NOT NULL DEFAULT 2, failures INT NOT NULL DEFAULT 0, on_backup BOOLEAN NOT NULL DEFAULT FALSE,
 notes VARCHAR(1000) NOT NULL DEFAULT '', version BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;
CREATE TABLE model_invocation (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, connection_id BIGINT NOT NULL, model VARCHAR(150) NOT NULL,
 request_ref VARCHAR(64),success BOOLEAN NOT NULL,tokens BIGINT,occurred_at DATETIME(6) NOT NULL,
 KEY ix_scope_time(scope_id,occurred_at)
) ENGINE=InnoDB;
CREATE TABLE model_management_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,scope_id BIGINT NOT NULL,actor_id BIGINT NOT NULL,action VARCHAR(32) NOT NULL,
 entity_id BIGINT,version BIGINT NOT NULL,occurred_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
INSERT INTO model_connection(scope_id,model,provider,endpoint,enabled,notes) SELECT scope_id,model,'TokEasy',endpoint,TRUE,'' FROM model_config WHERE model<>'';
INSERT INTO model_route(scope_id,primary_id,version) SELECT scope_id,id,1 FROM model_connection;
