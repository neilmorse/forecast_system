-- Implements: [REQ-01] [AC-25], user_db ownership and current authorization.
USE user_db;

CREATE TABLE user_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    username VARCHAR(191) NOT NULL,
    password_hash VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_account_username (username),
    CONSTRAINT chk_user_account_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE user_role (
    user_id BIGINT NOT NULL,
    role_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (user_id, role_code),
    CONSTRAINT fk_user_role_user FOREIGN KEY (user_id)
        REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_user_role_code CHECK (
        role_code IN ('SYSTEM_ADMIN', 'AUDITOR', 'PROGRAM_LEAD', 'TEACHER', 'DATA_ANALYST')
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE auth_scope (
    id BIGINT NOT NULL,
    label VARCHAR(191) NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE TABLE scope_grant (
    user_id BIGINT NOT NULL,
    scope_id BIGINT NOT NULL,
    PRIMARY KEY (user_id, scope_id),
    KEY ix_scope_grant_scope (scope_id),
    CONSTRAINT fk_scope_grant_user FOREIGN KEY (user_id)
        REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_scope_grant_scope FOREIGN KEY (scope_id)
        REFERENCES auth_scope (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB;

CREATE TABLE revoked_token (
    token_id VARBINARY(128) NOT NULL,
    user_id BIGINT NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    PRIMARY KEY (token_id),
    KEY ix_revoked_token_user (user_id),
    CONSTRAINT fk_revoked_token_user FOREIGN KEY (user_id)
        REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB;
