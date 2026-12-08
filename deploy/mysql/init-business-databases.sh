# Sourced by the MySQL image entrypoint during first initialization.
ai_db_password=${AI_DB_PASSWORD//\'/\'\'}
docker_process_sql --database=mysql <<SQL
SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
CREATE DATABASE ai_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE USER 'ai_service'@'%' IDENTIFIED BY '$ai_db_password';
GRANT ALL PRIVILEGES ON ai_db.* TO 'ai_service'@'%';
SQL
unset ai_db_password
