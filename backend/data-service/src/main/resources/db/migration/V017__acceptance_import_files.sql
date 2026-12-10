USE data_db;

-- Business environments register sample files by raw upload digest.
CREATE TABLE acceptance_import_file (
    file_digest BINARY(32) PRIMARY KEY,
    description VARCHAR(191) NOT NULL
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4;
