-- Implements: [AC-19] [INV-07]. The original successful batch owns the scope and raw file digest.
USE data_db;

CREATE TABLE successful_import (
    scope_id BIGINT NOT NULL,
    file_digest BINARY(32) NOT NULL,
    batch_id BIGINT NOT NULL,
    PRIMARY KEY (scope_id, file_digest),
    UNIQUE KEY uk_successful_import_batch (scope_id, batch_id),
    KEY ix_successful_import_batch_file (scope_id, batch_id, file_digest),
    CONSTRAINT fk_successful_import_batch FOREIGN KEY (scope_id, batch_id, file_digest)
        REFERENCES import_batch (scope_id, id, file_digest)
) ENGINE = InnoDB;

-- M1 already serialized commits by scope and reused the original committed digest.
INSERT INTO successful_import (scope_id, file_digest, batch_id)
SELECT scope_id, file_digest, id FROM import_batch WHERE status = 'COMMITTED';
