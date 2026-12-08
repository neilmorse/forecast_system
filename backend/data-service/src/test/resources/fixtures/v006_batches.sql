-- Implements: [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31]. Load after V006 and fixtures/scopes.sql.
START TRANSACTION;
UPDATE scope_source_policy
SET retain_fields = JSON_ARRAY_APPEND(retain_fields, '$', 'confirmationBasis'),
    display_fields = JSON_ARRAY_APPEND(display_fields, '$', 'confirmationBasis')
WHERE scope_id = 101 AND source_id = 201;

-- 10 is the initial publication. 11 supplements its unknown headcount after confirmation.
-- File digests below are SHA-256 of the UTF-8 V006 standard CSV header and one record, both CRLF terminated.
INSERT INTO import_batch (id, scope_id, uploaded_by, file_digest, status, revision, created_at, completed_at) VALUES
    (10, 101, 10101, UNHEX('f9077d87dff2f4769d7e3a13cfdd517ccafdf436ebacc3a58a0a71bbac146117'), 'COMMITTED', 1, '2026-11-26 08:00:00', '2026-11-26 08:10:00'),
    (11, 101, 10101, UNHEX('9f792a272e0cb38018c5be3605448d6a6fe49f81c1c7a8661cda14a9521f86dd'), 'COMMITTED', 2, '2026-11-26 09:00:00', '2026-11-26 09:10:00'),
    (12, 101, 10101, UNHEX('1ed427f3d11afaa648c65a9c10fe394286abde53996007a53c7aaeb975301f03'), 'REJECTED', 1, '2026-11-26 10:00:00', '2026-11-26 10:01:00'),
    (13, 101, 10101, UNHEX('652b0f4214d2aa2b0cee6fa8ca958f5b3d7842269b65a9f2317eb2b550df1e78'), 'READY', 2, '2026-11-26 11:00:00', NULL),
    (14, 101, 10101, UNHEX('ade3c46d2d541f7ee42c906ae8e4e4190b64339e89ca47d64de3ffa33149c70a'), 'REVIEW_REQUIRED', 1, '2026-11-26 12:00:00', NULL);

SET @name_digest = UNHEX(SHA2(CONCAT(UNHEX('0000000F'), '合成企业甲', UNHEX('00000009'), '采购员'), 256));
SET @url = 'https://recruitment.example.test/v006/21';
SET @url_digest = UNHEX(SHA2(CONCAT(UNHEX(LPAD(HEX(OCTET_LENGTH(@url)), 8, '0')), @url), 256));
INSERT INTO recruitment_publication
    (id, scope_id, company_name, job_title, headcount, effective_at, record_version, name_digest)
VALUES (21, 101, '合成企业甲', '采购员', '5', '2026-11-26 08:10:00', 2, @name_digest);

SET @names = JSON_OBJECT('companyName', '合成企业甲', 'jobTitle', '采购员');
SET @matched = JSON_OBJECT('identifiers', JSON_ARRAY(JSON_OBJECT('kind', 'ORIGINAL_URL',
    'digest', LOWER(HEX(@url_digest)), 'publicationId', 21)), 'publicationId', 21, 'recordVersion', 2,
    'candidatePublicationIds', JSON_ARRAY(21));
SET @invalid = JSON_ARRAY(JSON_OBJECT('severity', 'ERROR', 'code', 'INVALID_FIELD',
    'rowNumber', 2, 'field', 'headcount', 'message', '招聘人数须为正整数或留空'));

INSERT INTO import_row
    (scope_id, batch_id, `row_number`, source_id, obtained_at, original_url, provenance, publication_id,
     action, fields, match_snapshot, issues) VALUES
    (101, 10, 2, 201, '2026-11-26 07:50:00', @url, '合成交付第 10 条', 21, 'INSERT', @names,
     JSON_OBJECT('identifiers', JSON_ARRAY(JSON_OBJECT('kind', 'ORIGINAL_URL', 'digest', LOWER(HEX(@url_digest)),
        'publicationId', NULL)), 'publicationId', NULL, 'recordVersion', NULL, 'candidatePublicationIds', JSON_ARRAY()), JSON_ARRAY()),
    (101, 11, 2, 201, '2026-11-26 08:50:00', @url, '合成交付第 11 条', 21, 'UPDATE',
     JSON_SET(@names, '$.headcount', '5'), JSON_SET(@matched, '$.recordVersion', 1), JSON_ARRAY()),
    (101, 12, 2, 201, '2026-11-26 09:50:00', @url, '合成交付第 12 条', NULL, NULL, @names, NULL, @invalid),
    (101, 13, 2, 201, '2026-11-26 10:50:00', @url, '合成交付第 13 条', 21, 'UPDATE',
     JSON_SET(@names, '$.headcount', '6'), @matched, JSON_ARRAY()),
    (101, 14, 2, 201, '2026-11-26 11:50:00', @url, '合成交付第 14 条', 21, 'UPDATE',
     JSON_SET(@names, '$.headcount', '7'), @matched, JSON_ARRAY());

INSERT INTO publication_source (id, scope_id, publication_id, source_id, batch_id, `row_number`, obtained_at, original_url, provenance)
SELECT batch_id + 20, scope_id, publication_id, source_id, batch_id, `row_number`, obtained_at, original_url, provenance
FROM import_row WHERE scope_id = 101 AND batch_id IN (10, 11);
INSERT INTO publication_identifier (scope_id, kind, identifier_digest, publication_id, evidence_id)
VALUES (101, 'ORIGINAL_URL', @url_digest, 21, 30);
INSERT INTO publication_field_source (scope_id, publication_id, field_code, evidence_id)
VALUES (101, 21, 'companyName', 30), (101, 21, 'jobTitle', 30), (101, 21, 'headcount', 31);
INSERT INTO import_field_change
    (scope_id, batch_id, `row_number`, field_code, previous_value, proposed_value, previous_evidence_id,
     basis, confirmed_by, confirmed_at) VALUES
    (101, 11, 2, 'headcount', NULL, '5', NULL, '已复核合成交付第 11 条', 10101, '2026-11-26 09:08:00'),
    (101, 13, 2, 'headcount', '5', '6', 31, '已复核合成交付第 13 条', 10101, '2026-11-26 11:08:00'),
    (101, 14, 2, 'headcount', '5', '7', 31, NULL, NULL, NULL);
INSERT INTO successful_import (scope_id, file_digest, batch_id)
SELECT scope_id, file_digest, id FROM import_batch WHERE status = 'COMMITTED';
COMMIT;
