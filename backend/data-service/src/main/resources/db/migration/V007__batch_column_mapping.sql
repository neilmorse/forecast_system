-- Implements: [REQ-02] [AC-19] [AC-27] [AC-28] [AC-29] [AC-30] [AC-31].
USE data_db;

CREATE TABLE import_column_mapping (
    scope_id BIGINT NOT NULL,
    batch_id BIGINT NOT NULL,
    source_index INT UNSIGNED NOT NULL,
    source_name TEXT,
    target_field VARCHAR(32),
    match_method VARCHAR(16) NOT NULL,
    confirmed TINYINT NOT NULL DEFAULT 0,
    identity_basis TEXT,
    samples JSON NOT NULL DEFAULT (JSON_ARRAY()),
    PRIMARY KEY (scope_id, batch_id, source_index),
    CONSTRAINT fk_import_column_mapping_batch FOREIGN KEY (scope_id, batch_id)
        REFERENCES import_batch (scope_id, id),
    CONSTRAINT chk_mapping_source_index CHECK (source_index >= 1),
    CONSTRAINT chk_mapping_match_method CHECK (match_method IN ('SAME_NAME', 'MANUAL', 'UNMATCHED')),
    CONSTRAINT chk_mapping_unmatched CHECK (match_method <> 'UNMATCHED' OR target_field IS NULL),
    CONSTRAINT chk_mapping_target_field CHECK (target_field IN (
        'companyName', 'jobTitle', 'publishedOn', 'headcount', 'region', 'workCity', 'industryCategory',
        'education', 'experience', 'salary', 'descriptionExcerpt', 'skillRequirements', 'toolRequirements',
        'engineeringCapabilities', 'sourceChannel', 'obtainedAt', 'sourcePublicationNumber', 'originalUrl', 'provenance'
    )),
    CONSTRAINT chk_mapping_confirmed CHECK (confirmed IN (0, 1)),
    CONSTRAINT chk_mapping_samples CHECK (JSON_TYPE(samples) = 'ARRAY')
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

ALTER TABLE recruitment_publication
    ADD COLUMN work_city LONGTEXT,
    ADD COLUMN industry_category LONGTEXT;

ALTER TABLE import_row
    ADD COLUMN missing_analysis_fields JSON,
    ADD CONSTRAINT chk_import_row_missing_analysis_fields CHECK (JSON_TYPE(missing_analysis_fields) = 'ARRAY');

-- The existing completed_at check already limits completion times to COMMITTED and REJECTED.
ALTER TABLE import_batch
    ADD COLUMN file_name TEXT,
    ADD COLUMN processed_at DATETIME(6),
    DROP CHECK chk_import_batch_status,
    ADD CONSTRAINT chk_import_batch_mapping_status CHECK (
        status IN ('MAPPING_REQUIRED', 'PENDING_VALIDATION', 'READY', 'REVIEW_REQUIRED', 'COMMITTED', 'REJECTED')
    );

START TRANSACTION;
UPDATE import_batch SET processed_at = COALESCE(completed_at, created_at);
-- V006 had no confirmed mappings. Keep preview rows and evidence for subsequent comparison.
UPDATE import_batch SET status = 'MAPPING_REQUIRED', revision = revision + 1
WHERE status IN ('READY', 'REVIEW_REQUIRED');
COMMIT;
