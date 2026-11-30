-- Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25].
USE data_db;

CREATE TABLE scope_control (
    scope_id BIGINT NOT NULL,
    PRIMARY KEY (scope_id),
    CONSTRAINT chk_scope_control_id CHECK (scope_id > 0)
) ENGINE = InnoDB;

CREATE TABLE source_channel (
    id BIGINT NOT NULL AUTO_INCREMENT,
    name VARCHAR(191) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_source_channel_name (name)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE scope_source_policy (
    scope_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    can_acquire TINYINT NOT NULL DEFAULT 0,
    retain_fields JSON NOT NULL,
    display_fields JSON NOT NULL,
    PRIMARY KEY (scope_id, source_id),
    CONSTRAINT fk_scope_source_policy_scope FOREIGN KEY (scope_id)
        REFERENCES scope_control (scope_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_scope_source_policy_source FOREIGN KEY (source_id)
        REFERENCES source_channel (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_scope_source_policy_acquire CHECK (can_acquire IN (0, 1)),
    CONSTRAINT chk_scope_source_policy_retain CHECK (JSON_TYPE(retain_fields) = 'ARRAY'),
    CONSTRAINT chk_scope_source_policy_display CHECK (JSON_TYPE(display_fields) = 'ARRAY')
) ENGINE = InnoDB;
