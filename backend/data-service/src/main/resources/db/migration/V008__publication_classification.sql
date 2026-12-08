USE data_db;

CREATE TABLE publication_classification (
    scope_id BIGINT NOT NULL,
    publication_id BIGINT NOT NULL,
    record_version BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    label VARCHAR(191) NOT NULL,
    reviewed_by BIGINT NOT NULL,
    reviewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (scope_id, publication_id, record_version, kind, label),
    FOREIGN KEY (scope_id, publication_id) REFERENCES recruitment_publication(scope_id, id) ON DELETE CASCADE,
    CHECK (kind IN ('JOB_FAMILY','SKILL'))
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

ALTER TABLE scope_source_policy
    ADD COLUMN teaching_fields JSON NOT NULL DEFAULT (JSON_ARRAY()) INVISIBLE,
    ADD CHECK (JSON_TYPE(teaching_fields)='ARRAY');

ALTER TABLE publication_classification
    ADD COLUMN family_version BIGINT GENERATED ALWAYS AS (IF(kind='JOB_FAMILY',record_version,NULL)) STORED,
    ADD UNIQUE KEY uk_publication_family (scope_id,publication_id,family_version);
