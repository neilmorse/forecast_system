USE ai_db;
ALTER TABLE model_task ADD candidates JSON, ADD KEY ix_publication_history(scope_id,actor_id,publication_id,id);
