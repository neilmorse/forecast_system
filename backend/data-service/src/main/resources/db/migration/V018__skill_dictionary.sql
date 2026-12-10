USE data_db;
CREATE TABLE skill_dictionary(id BIGINT AUTO_INCREMENT PRIMARY KEY,scope_id BIGINT NOT NULL,label VARCHAR(191) NOT NULL,
 category VARCHAR(64) NOT NULL,version BIGINT NOT NULL DEFAULT 1,UNIQUE KEY uk_scope_label(scope_id,label)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
CREATE TABLE skill_dictionary_alias(scope_id BIGINT NOT NULL,term VARCHAR(191) NOT NULL,tag_id BIGINT NOT NULL,
 PRIMARY KEY(scope_id,term),FOREIGN KEY(tag_id) REFERENCES skill_dictionary(id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
