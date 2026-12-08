-- Implements: [REQ-01] [REQ-02] [INV-01] [AC-24] [AC-25].
START TRANSACTION;

INSERT INTO scope_control (scope_id) VALUES (101), (102);

INSERT INTO source_channel (id, name) VALUES
    (201, '合成招聘公告甲'),
    (202, '合成招聘公告乙'),
    (203, '合成岗位证据来源'),
    (204, '合成禁止新取得来源');

SET @baseline_fields = JSON_ARRAY(
    'companyName', 'jobTitle', 'publishedOn', 'headcount', 'region', 'workCity', 'industryCategory', 'education', 'experience',
    'salary', 'descriptionExcerpt', 'skillRequirements', 'toolRequirements', 'engineeringCapabilities',
    'sourceChannel', 'obtainedAt', 'sourcePublicationNumber', 'originalUrl', 'provenance'
);

INSERT INTO scope_source_policy (scope_id, source_id, can_acquire, retain_fields, display_fields) VALUES
    (101, 201, 1, @baseline_fields, @baseline_fields),
    (102, 202, 1, @baseline_fields, @baseline_fields),
    (101, 203, 1,
        JSON_ARRAY('sourceChannel', 'provenance', 'skillRequirements', 'descriptionExcerpt', 'salary'),
        JSON_ARRAY('sourceChannel', 'provenance', 'skillRequirements', 'descriptionExcerpt', 'region')),
    (101, 204, 0, JSON_ARRAY('skillRequirements'), JSON_ARRAY('skillRequirements'));

COMMIT;
