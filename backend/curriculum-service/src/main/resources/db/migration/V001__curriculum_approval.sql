USE curriculum_db;
CREATE TABLE suggestion (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, publication_id BIGINT NOT NULL, title VARCHAR(191) NOT NULL,
 body TEXT NOT NULL, status VARCHAR(16) NOT NULL, reason TEXT, actor_id BIGINT NOT NULL, version BIGINT NOT NULL, created_at DATETIME(6) NOT NULL,
 KEY ix_suggestion_scope(scope_id,id)
) ENGINE=InnoDB;
CREATE TABLE effective_course (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, name VARCHAR(191) NOT NULL, body TEXT, skills TEXT,
 version BIGINT NOT NULL, approved_by BIGINT, effective_at DATETIME(6), UNIQUE KEY uk_course(scope_id,name)
) ENGINE=InnoDB;
CREATE TABLE course_draft (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, suggestion_id BIGINT NOT NULL UNIQUE, course_id BIGINT NOT NULL,
 base_version BIGINT NOT NULL, version BIGINT NOT NULL, status VARCHAR(16) NOT NULL, teacher_id BIGINT, body TEXT NOT NULL, skills TEXT,
 reason TEXT, FOREIGN KEY(suggestion_id) REFERENCES suggestion(id), FOREIGN KEY(course_id) REFERENCES effective_course(id),
 KEY ix_draft_scope(scope_id,id)
) ENGINE=InnoDB;
CREATE TABLE course_audit (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, scope_id BIGINT NOT NULL, entity VARCHAR(16) NOT NULL, entity_id BIGINT NOT NULL, actor_id BIGINT NOT NULL,
 action VARCHAR(16) NOT NULL, version BIGINT NOT NULL, reason TEXT, snapshot JSON NOT NULL, occurred_at DATETIME(6) NOT NULL,
 KEY ix_course_audit(scope_id,entity,entity_id,id)
) ENGINE=InnoDB;
