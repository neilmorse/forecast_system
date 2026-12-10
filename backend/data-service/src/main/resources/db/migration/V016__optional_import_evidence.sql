USE data_db;

ALTER TABLE publication_source
    DROP CHECK chk_publication_source_provenance,
    MODIFY obtained_at DATETIME(6) NULL;

INSERT INTO source_channel (name) VALUES ('文件导入（原始来源未提供）');
