-- AC-38: prior successful Excel imports had a single sheet. CSV uses the same default.
USE data_db;
ALTER TABLE import_batch ADD COLUMN sheet_index INT UNSIGNED NOT NULL DEFAULT 0;
ALTER TABLE successful_import
    ADD COLUMN sheet_index INT UNSIGNED NOT NULL DEFAULT 0,
    DROP PRIMARY KEY, ADD PRIMARY KEY (scope_id, file_digest, sheet_index);
