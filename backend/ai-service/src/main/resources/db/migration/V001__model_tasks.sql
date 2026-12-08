USE ai_db;
CREATE TABLE model_config (
 scope_id BIGINT PRIMARY KEY, version BIGINT NOT NULL, endpoint VARCHAR(255) NOT NULL, model VARCHAR(191) NOT NULL,
 actor_id BIGINT NOT NULL, configured_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
CREATE TABLE model_task (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, actor_id BIGINT NOT NULL, request_id CHAR(36) NOT NULL,
 publication_id BIGINT NOT NULL, config_version BIGINT NOT NULL, model VARCHAR(191) NOT NULL, endpoint VARCHAR(255) NOT NULL,
 input_fields JSON NOT NULL, status VARCHAR(16) NOT NULL, result TEXT, failure VARCHAR(255), created_at DATETIME(6) NOT NULL,
 completed_at DATETIME(6), UNIQUE KEY uk_request(scope_id,actor_id,request_id), KEY ix_history(scope_id,actor_id,id)
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4;
CREATE TABLE model_config_audit (
 scope_id BIGINT NOT NULL, version BIGINT NOT NULL, actor_id BIGINT NOT NULL, endpoint VARCHAR(255) NOT NULL, model VARCHAR(191) NOT NULL,
 configured_at DATETIME(6) NOT NULL, PRIMARY KEY(scope_id,version)
) ENGINE=InnoDB;
