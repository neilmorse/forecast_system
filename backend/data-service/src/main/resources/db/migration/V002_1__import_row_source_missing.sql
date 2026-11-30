-- Implements: [REQ-02] [INV-01] [AC-18] [AC-25].
USE data_db;

ALTER TABLE import_row
    ADD COLUMN source_missing TINYINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_import_row_source_missing CHECK (
        source_missing IN (0, 1) AND (source_missing = 0 OR (source_id IS NULL AND action IS NULL))
    );
