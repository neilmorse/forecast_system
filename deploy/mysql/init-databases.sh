# Sourced by the MySQL image entrypoint on first initialization.
user_db_password=${USER_DB_PASSWORD//\'/\'\'}
data_db_password=${DATA_DB_PASSWORD//\'/\'\'}

docker_process_sql --database=mysql <<SQL
SET SESSION sql_mode = 'NO_BACKSLASH_ESCAPES';
CREATE DATABASE user_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE DATABASE data_db CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE USER 'user_service'@'%' IDENTIFIED BY '$user_db_password';
CREATE USER 'data_service'@'%' IDENTIFIED BY '$data_db_password';
GRANT ALL PRIVILEGES ON user_db.* TO 'user_service'@'%';
GRANT ALL PRIVILEGES ON data_db.* TO 'data_service'@'%';
SQL

unset user_db_password data_db_password
