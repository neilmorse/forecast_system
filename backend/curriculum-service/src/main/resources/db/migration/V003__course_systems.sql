USE curriculum_db;
CREATE TABLE course_system (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, major VARCHAR(191) NOT NULL,
 academic_year VARCHAR(32) NOT NULL, version_label VARCHAR(32) NOT NULL, notes TEXT NOT NULL,
 tags JSON NOT NULL, tag_revision BIGINT NOT NULL DEFAULT 0, synced_at DATETIME(6), UNIQUE KEY uk_system(scope_id,major,academic_year,version_label)
) ENGINE=InnoDB;

ALTER TABLE effective_course
 ADD system_id BIGINT NULL, ADD course_code VARCHAR(64), ADD category VARCHAR(16),
 ADD semester TINYINT, ADD credits DECIMAL(5,1), ADD hours INT, ADD owner VARCHAR(191),
 ADD syllabus JSON, ADD system_key BIGINT GENERATED ALWAYS AS (COALESCE(system_id,0)) STORED,
 DROP INDEX uk_course, ADD UNIQUE KEY uk_course(scope_id,system_key,name),
 ADD UNIQUE KEY uk_course_code(system_id,course_code), ADD FOREIGN KEY(system_id) REFERENCES course_system(id);

ALTER TABLE course_draft MODIFY suggestion_id BIGINT NULL, ADD syllabus JSON;
