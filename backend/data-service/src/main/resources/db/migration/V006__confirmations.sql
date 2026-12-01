-- Implements: [AC-21] [AC-22] [INV-07]. A confirmation belongs to its stored preview difference.
USE data_db;

ALTER TABLE import_field_change
    ADD COLUMN basis LONGTEXT,
    ADD COLUMN confirmed_by BIGINT,
    ADD COLUMN confirmed_at DATETIME(6),
    ADD CONSTRAINT chk_import_field_change_confirmation CHECK (
        (basis IS NULL AND confirmed_by IS NULL AND confirmed_at IS NULL)
        OR (basis IS NOT NULL AND REGEXP_LIKE(basis, '[^[:space:]]')
            AND confirmed_by IS NOT NULL AND confirmed_by > 0 AND confirmed_at IS NOT NULL)
    );
