USE data_db;
ALTER TABLE publication_classification
    DROP CHECK publication_classification_chk_1,
    ADD CONSTRAINT chk_classification_kind CHECK (kind IN ('JOB_FAMILY','SKILL','AI_REQUIRED','AI_ABSENT')),
    ADD COLUMN collaboration_version BIGINT GENERATED ALWAYS AS
        (IF(kind IN ('AI_REQUIRED','AI_ABSENT'),record_version,NULL)) STORED,
    ADD UNIQUE KEY uk_collaboration_review (scope_id,publication_id,collaboration_version);
