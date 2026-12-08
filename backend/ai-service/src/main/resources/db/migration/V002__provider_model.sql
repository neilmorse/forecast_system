USE ai_db;
ALTER TABLE model_task ADD provider_model VARCHAR(191), ADD publication_version BIGINT;
