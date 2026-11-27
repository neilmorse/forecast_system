-- Implements: [REQ-01] [AC-25], synthetic accounts and scopes from the T005 baseline.
-- Bind the three password hashes in this session before loading this test fixture.
INSERT INTO auth_scope (id, label) VALUES
    (101, '合成授权范围甲'),
    (102, '合成授权范围乙');

INSERT INTO user_account (id, username, password_hash, status) VALUES
    (10101, 'synthetic-analyst-a', @analyst_a_password_hash, 'ACTIVE'),
    (10201, 'synthetic-analyst-b', @analyst_b_password_hash, 'ACTIVE'),
    (10102, 'synthetic-teacher-a', @teacher_a_password_hash, 'ACTIVE');

INSERT INTO user_role (user_id, role_code) VALUES
    (10101, 'DATA_ANALYST'),
    (10201, 'DATA_ANALYST'),
    (10102, 'TEACHER');

INSERT INTO scope_grant (user_id, scope_id) VALUES
    (10101, 101),
    (10201, 102),
    (10102, 101);
