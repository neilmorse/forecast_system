-- Implements: [REQ-02] [AC-19] [AC-20] [AC-23] [INV-03].
USE data_db;

CREATE TABLE publication_identifier (
    scope_id BIGINT NOT NULL,
    kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    identifier_digest BINARY(32) NOT NULL,
    publication_id BIGINT NOT NULL,
    evidence_id BIGINT NOT NULL,
    PRIMARY KEY (scope_id, kind, identifier_digest),
    KEY ix_publication_identifier_evidence (scope_id, publication_id, evidence_id),
    CONSTRAINT fk_publication_identifier_evidence FOREIGN KEY (scope_id, publication_id, evidence_id)
        REFERENCES publication_source (scope_id, publication_id, id),
    CONSTRAINT chk_publication_identifier_kind CHECK (kind IN ('SOURCE_NUMBER', 'ORIGINAL_URL'))
) ENGINE = InnoDB;
