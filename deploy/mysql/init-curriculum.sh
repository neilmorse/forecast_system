# Sourced by the MySQL image entrypoint during first initialization.
curriculum_db_password=${CURRICULUM_DB_PASSWORD//\'/\'\'}
docker_process_sql --database=mysql <<SQL
SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
CREATE DATABASE curriculum_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE USER 'curriculum_service'@'%' IDENTIFIED BY '$curriculum_db_password';
GRANT ALL PRIVILEGES ON curriculum_db.* TO 'curriculum_service'@'%';
SQL
unset curriculum_db_password
