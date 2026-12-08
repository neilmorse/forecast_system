USE data_db;
CREATE TABLE campus_report (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    scope_id BIGINT NOT NULL,
    publication_id BIGINT NOT NULL,
    title VARCHAR(191) NOT NULL,
    body TEXT NOT NULL,
    author_id BIGINT NOT NULL,
    reviewer_id BIGINT,
    status VARCHAR(16) NOT NULL,
    version BIGINT NOT NULL,
    reason TEXT,
    published_at DATETIME(6),
    KEY ix_report_scope(scope_id,id),
    CHECK(status IN ('DRAFT','PENDING','RETURNED','PUBLISHED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
