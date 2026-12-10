USE data_db;
ALTER TABLE scope_source_policy ADD lead_verify_original BOOLEAN NOT NULL DEFAULT FALSE INVISIBLE;
