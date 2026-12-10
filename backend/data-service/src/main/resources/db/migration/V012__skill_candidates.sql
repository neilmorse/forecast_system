USE data_db;
CREATE TABLE skill_candidate (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, publication_id BIGINT NOT NULL,
 record_version BIGINT NOT NULL, field_code VARCHAR(32) NOT NULL, term VARCHAR(191) NOT NULL, evidence VARCHAR(1000) NOT NULL,
 evidence_digest BINARY(32) NOT NULL, canonical_label VARCHAR(191), reviewed_by BIGINT,
 UNIQUE KEY uk_candidate (scope_id,publication_id,record_version,field_code,term,evidence_digest),
 KEY ix_pending(scope_id,id),
 FOREIGN KEY(scope_id,publication_id) REFERENCES recruitment_publication(scope_id,id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
