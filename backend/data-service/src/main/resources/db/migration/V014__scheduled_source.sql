USE data_db;
CREATE TABLE scheduled_source (
 scope_id BIGINT NOT NULL, source_id BIGINT NOT NULL, worker_id BIGINT NOT NULL, period_seconds INT NOT NULL,
 version BIGINT NOT NULL DEFAULT 1, due_at DATETIME(6) NOT NULL, last_success DATETIME(6), gap_since DATETIME(6),
 pause_reason VARCHAR(32), lease CHAR(36), lease_until DATETIME(6),
 PRIMARY KEY(scope_id,source_id), FOREIGN KEY(scope_id,source_id) REFERENCES scope_source_policy(scope_id,source_id)
) ENGINE=InnoDB;
CREATE TABLE scheduled_source_event (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,scope_id BIGINT NOT NULL,source_id BIGINT NOT NULL,actor_id BIGINT NOT NULL,
 action VARCHAR(24) NOT NULL,reason VARCHAR(32),batch_id BIGINT,gap_start DATETIME(6),occurred_at DATETIME(6) NOT NULL,
 KEY ix_source_event(scope_id,source_id,id)
) ENGINE=InnoDB;
