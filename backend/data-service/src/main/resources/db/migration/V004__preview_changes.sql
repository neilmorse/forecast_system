-- Implements: [REQ-02] [INV-01] [AC-21] [AC-22].
USE data_db;

CREATE TABLE publication_field_source (
    scope_id BIGINT NOT NULL,
    publication_id BIGINT NOT NULL,
    field_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    evidence_id BIGINT NOT NULL,
    PRIMARY KEY (scope_id, publication_id, field_code),
    KEY ix_publication_field_source_evidence (scope_id, publication_id, evidence_id),
    CONSTRAINT fk_publication_field_source_evidence FOREIGN KEY (scope_id, publication_id, evidence_id)
        REFERENCES publication_source (scope_id, publication_id, id)
) ENGINE = InnoDB;

CREATE TABLE import_field_change (
    scope_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    `row_number` INT UNSIGNED NOT NULL,
    field_code VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    previous_value LONGTEXT,
    proposed_value LONGTEXT NOT NULL,
    previous_evidence_id BIGINT,
    PRIMARY KEY (scope_id, batch_id, `row_number`, field_code),
    KEY ix_import_field_change_previous_evidence (scope_id, previous_evidence_id),
    CONSTRAINT fk_import_field_change_row FOREIGN KEY (scope_id, batch_id, `row_number`)
        REFERENCES import_row (scope_id, batch_id, `row_number`),
    CONSTRAINT fk_import_field_change_previous_evidence FOREIGN KEY (scope_id, previous_evidence_id)
        REFERENCES publication_source (scope_id, id),
    CONSTRAINT chk_import_field_change_proposed CHECK (REGEXP_LIKE(proposed_value, '[^[:space:]]'))
) ENGINE = InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
