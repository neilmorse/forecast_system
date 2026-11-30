-- Implements: [REQ-02] [INV-01] [INV-07] [AC-02] [AC-18].
USE data_db;

CREATE TABLE recruitment_publication (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    company_name LONGTEXT NOT NULL,
    job_title LONGTEXT NOT NULL,
    published_on DATE,
    headcount LONGTEXT CHARACTER SET ascii COLLATE ascii_bin,
    region LONGTEXT,
    education LONGTEXT,
    experience LONGTEXT,
    salary LONGTEXT,
    description_excerpt LONGTEXT,
    skill_requirements LONGTEXT,
    tool_requirements LONGTEXT,
    engineering_capabilities LONGTEXT,
    effective_at DATETIME(6) NOT NULL,
    record_version BIGINT NOT NULL DEFAULT 1,
    name_digest BINARY(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_publication_scope_id (scope_id, id),
    KEY ix_publication_scope_effective (scope_id, effective_at DESC, id DESC),
    KEY ix_publication_scope_names (scope_id, name_digest),
    CONSTRAINT fk_publication_scope FOREIGN KEY (scope_id) REFERENCES scope_control (scope_id),
    CONSTRAINT chk_publication_name CHECK (
        REGEXP_LIKE(company_name, '[^[:space:]]') AND REGEXP_LIKE(job_title, '[^[:space:]]')
    ),
    CONSTRAINT chk_publication_headcount CHECK (
        headcount IS NULL OR (REGEXP_LIKE(headcount, '^[1-9]') AND NOT REGEXP_LIKE(headcount, '[^0-9]'))
    ),
    CONSTRAINT chk_publication_version CHECK (record_version >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE import_batch (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    uploaded_by BIGINT NOT NULL,
    file_digest BINARY(32) NOT NULL,
    status VARCHAR(20) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 1,
    created_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6),
    issues JSON NOT NULL DEFAULT (JSON_ARRAY()),
    PRIMARY KEY (id),
    UNIQUE KEY uk_import_batch_scope_id (scope_id, id),
    UNIQUE KEY uk_import_batch_file (scope_id, id, file_digest),
    KEY ix_import_batch_scope_created (scope_id, created_at DESC, id DESC),
    CONSTRAINT fk_import_batch_scope FOREIGN KEY (scope_id) REFERENCES scope_control (scope_id),
    CONSTRAINT chk_import_batch_status CHECK (status IN ('READY', 'REVIEW_REQUIRED', 'REJECTED', 'COMMITTED')),
    CONSTRAINT chk_import_batch_revision CHECK (revision >= 1),
    CONSTRAINT chk_import_batch_completed CHECK ((status IN ('REJECTED', 'COMMITTED')) = (completed_at IS NOT NULL)),
    CONSTRAINT chk_import_batch_issues CHECK (JSON_TYPE(issues) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE import_row (
    scope_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    `row_number` INT UNSIGNED NOT NULL,
    source_id BIGINT,
    obtained_at DATETIME(6),
    source_publication_number LONGTEXT,
    original_url LONGTEXT,
    provenance LONGTEXT,
    publication_id BIGINT,
    action VARCHAR(8),
    fields JSON NOT NULL DEFAULT (JSON_OBJECT()),
    match_snapshot JSON,
    issues JSON NOT NULL DEFAULT (JSON_ARRAY()),
    PRIMARY KEY (scope_id, batch_id, `row_number`),
    KEY ix_import_row_policy (scope_id, source_id),
    KEY ix_import_row_publication (scope_id, publication_id),
    CONSTRAINT fk_import_row_batch FOREIGN KEY (scope_id, batch_id) REFERENCES import_batch (scope_id, id),
    CONSTRAINT fk_import_row_policy FOREIGN KEY (scope_id, source_id) REFERENCES scope_source_policy (scope_id, source_id),
    CONSTRAINT fk_import_row_publication FOREIGN KEY (scope_id, publication_id)
        REFERENCES recruitment_publication (scope_id, id),
    CONSTRAINT chk_import_row_number CHECK (`row_number` >= 2),
    CONSTRAINT chk_import_row_action CHECK (action IN ('INSERT', 'UPDATE', 'SKIP')),
    CONSTRAINT chk_import_row_fields CHECK (JSON_TYPE(fields) = 'OBJECT'),
    CONSTRAINT chk_import_row_snapshot CHECK (JSON_TYPE(match_snapshot) = 'OBJECT'),
    CONSTRAINT chk_import_row_issues CHECK (JSON_TYPE(issues) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE publication_source (
    id BIGINT NOT NULL AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    publication_id BIGINT NOT NULL,
    source_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    `row_number` INT UNSIGNED NOT NULL,
    obtained_at DATETIME(6) NOT NULL,
    source_publication_number LONGTEXT,
    original_url LONGTEXT,
    provenance LONGTEXT,
    PRIMARY KEY (id),
    UNIQUE KEY uk_publication_source_scope_id (scope_id, id),
    UNIQUE KEY uk_publication_source_evidence (scope_id, publication_id, id),
    UNIQUE KEY uk_publication_source_row (scope_id, batch_id, `row_number`),
    KEY ix_publication_source_policy (scope_id, source_id),
    CONSTRAINT fk_publication_source_publication FOREIGN KEY (scope_id, publication_id)
        REFERENCES recruitment_publication (scope_id, id),
    CONSTRAINT fk_publication_source_row FOREIGN KEY (scope_id, batch_id, `row_number`)
        REFERENCES import_row (scope_id, batch_id, `row_number`),
    CONSTRAINT fk_publication_source_policy FOREIGN KEY (scope_id, source_id)
        REFERENCES scope_source_policy (scope_id, source_id),
    CONSTRAINT chk_publication_source_provenance CHECK (
        COALESCE(REGEXP_LIKE(original_url, '[^[:space:]]'), 0)
        OR COALESCE(REGEXP_LIKE(provenance, '[^[:space:]]'), 0)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
