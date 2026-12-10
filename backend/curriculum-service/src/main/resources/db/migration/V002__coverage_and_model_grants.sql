USE curriculum_db;
CREATE TABLE course_coverage (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, course_id BIGINT NOT NULL, course_version BIGINT NOT NULL,
 publication_id BIGINT NOT NULL, publication_version BIGINT NOT NULL, evidence_field VARCHAR(32) NOT NULL,
 ability VARCHAR(191) NOT NULL, conclusion VARCHAR(16) NOT NULL, basis TEXT NOT NULL, teacher_id BIGINT NOT NULL,
 version BIGINT NOT NULL, assessed_at DATETIME(6) NOT NULL,
 UNIQUE KEY uk_coverage(scope_id,course_id,course_version,publication_id,publication_version,evidence_field,ability),
 FOREIGN KEY(course_id) REFERENCES effective_course(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE course_model_grant (
 scope_id BIGINT NOT NULL, course_id BIGINT NOT NULL, course_version BIGINT NOT NULL, allowed BOOLEAN NOT NULL,
 version BIGINT NOT NULL, actor_id BIGINT NOT NULL, granted_at DATETIME(6) NOT NULL,
 PRIMARY KEY(scope_id,course_id,course_version), FOREIGN KEY(course_id) REFERENCES effective_course(id)
) ENGINE=InnoDB;
