# 人才智库系统数据库设计

## 文档元信息

| 条目 | 内容 |
| --- | --- |
| 状态 | 设计草案已确认，本文件为人工导入里程碑正式设计 |
| 作者 | 待确认 |
| 日期 | 2026-12-07 |
| 关联需求文档版本 | `spec.md` 未声明版本号，采用含 2026-12-07 原型核验及 AC-27 至 AC-31 的人工导入契约 |
| 技术方案 | `plan.md` 的 MySQL 8.4 基线及分步导入、重传预览和历史兼容契约 |

[需求规格](./spec.md) · [技术方案](./plan.md)

## 设计背景与目标

授权数据分析员上传标准或异名表头的 XLSX 或 UTF-8 CSV，保存本批列映射，重传同一文件生成预览，核对逐行校验、重复提示和拟更新字段，经核验后整批提交，再查询批次结果、招聘发布与出处。本期以合成文件、预置身份和独立授权范围验收，覆盖 `REQ-01` 的登录与分权及 `REQ-02` 的人工导入。

数据设计保障同一授权范围内的发布身份唯一、成功文件只生效一次、正式数据整批提交、字段可追溯至来源，并在保存和查询时分别校验当前用途授权。定期接入、统计与趋势、AI、课程、完整账号管理及操作审计按后续里程碑设计。[规格范围与不变量](./spec.md#范围边界)

## 术语表 (Glossary)

| 术语 | 定义 |
| --- | --- |
| 企业、岗位 | 企业是用人单位，岗位是企业招聘的职位。人工导入依模板保留名称。 |
| 招聘发布 | 一次对外发布的招聘信息。同一岗位可以多次发布，同一发布可以从多个来源取得。 |
| 招聘需求 | 招聘发布表达的人数、技能、工具与工程能力等要求。 |
| 授权范围 | 用户获准访问的一组数据，使用稳定的范围 ID 标识。合成验收中各范围独立。 |
| 数据来源、来源证据 | 数据来源是招聘数据的取得渠道。来源证据记录某次取得时间、获准的原始链接、出处和可选来源编号。 |
| 可靠发布标识 | 用于确认同次发布的同来源发布编号或原始发布链接。企业与岗位同名仅作为疑似重复线索。 |
| 导入批次、导入行 | 批次跟踪一次文件处理及其结果。导入行按模板逻辑行号记录决策、来源及可定位问题。 |
| 本批列映射 | 将文件中从 1 起计的源列位置对应到标准目标字段。同名预填与人工修正均经分析员保存后生效。 |
| 预览快照、修订号 | 快照记录一次预览依赖的匹配事实。修订号识别同一批次当前映射、预览与核验状态，供并发检查。 |
| 核验依据 | 分析员核对原始出处后，为该行拟更新字段填写的依据，关联核验人及时间。 |
| 成功文件键 | 授权范围与原始文件字节 SHA-256 的组合。用于返回该文件已成功的原批次结果。 |

## 数据库选型说明

采用评审指定的关系型 MySQL 8.4，四库均使用 InnoDB 与 `utf8mb4`。本期具备实体模型的库为 `user_db` 和 `data_db`。`ai_db` 归 AI 服务，`curriculum_db` 归课程服务。网关通过用户服务获得身份能力，无业务库。[技术方案](./plan.md#1-审查结论与架构决策)

已知取舍是独立数据库归属约束了跨库事务，同范围控制行串行化降低了单范围写并发。单库使用主键、唯一约束、检查约束和外键。应用事务承担跨行状态、实时授权和预览复核。导入写事务显式使用 `READ COMMITTED`，通过已存在的范围控制行串行化写入。MySQL 8.4 的外键使用显式的父端主键或完整唯一键，以及左前缀匹配的子端索引。[MySQL 8.4 事务隔离](https://dev.mysql.com/doc/refman/8.4/en/innodb-transaction-isolation-levels.html) · [MySQL 8.4 外键](https://dev.mysql.com/doc/refman/8.4/en/create-table-foreign-keys.html)

## 概念数据模型 (CDM)

### 实体关系图

~~~mermaid
erDiagram
    USER_ACCOUNT ||--o{ USER_ROLE : holds
    USER_ACCOUNT ||--o{ SCOPE_GRANT : receives
    AUTH_SCOPE ||--o{ SCOPE_GRANT : authorizes
    USER_ACCOUNT ||--o{ REVOKED_TOKEN : owns
    AUTH_SCOPE ||..|| SCOPE_CONTROL : shares_scope_id
    SCOPE_CONTROL ||--o{ SCOPE_SOURCE_POLICY : controls
    SOURCE_CHANNEL ||--o{ SCOPE_SOURCE_POLICY : permits
    SCOPE_CONTROL ||--o{ IMPORT_BATCH : contains
    SCOPE_CONTROL ||--o{ RECRUITMENT_PUBLICATION : contains
    IMPORT_BATCH ||--o{ IMPORT_ROW : contains
    IMPORT_BATCH ||--o{ IMPORT_COLUMN_MAPPING : maps
    IMPORT_BATCH ||--o| SUCCESSFUL_IMPORT : records
    SCOPE_SOURCE_POLICY o|--o{ IMPORT_ROW : governs
    RECRUITMENT_PUBLICATION o|--o{ IMPORT_ROW : matches
    IMPORT_ROW ||--o{ IMPORT_FIELD_CHANGE : proposes
    IMPORT_ROW ||--o| PUBLICATION_SOURCE : contributes
    SCOPE_SOURCE_POLICY ||--o{ PUBLICATION_SOURCE : governs
    RECRUITMENT_PUBLICATION ||--|{ PUBLICATION_SOURCE : traces
    RECRUITMENT_PUBLICATION ||--o{ PUBLICATION_IDENTIFIER : identifies
    PUBLICATION_SOURCE ||--o{ PUBLICATION_IDENTIFIER : supports
    RECRUITMENT_PUBLICATION ||--|{ PUBLICATION_FIELD_SOURCE : attributes
    PUBLICATION_SOURCE ||--o{ PUBLICATION_FIELD_SOURCE : supports
    PUBLICATION_SOURCE o|--o{ IMPORT_FIELD_CHANGE : supports_previous_value
~~~

虚线表示跨库的 ID 对应。企业一对多岗位，岗位一对多招聘发布，招聘发布表达一组招聘需求。人工导入把企业与岗位建模为发布上的名称，把招聘需求建模为发布的字段。一个字段差异最多保存一份当前核验，随该差异保存。

### 核心实体清单

| 编号 | 实体或值对象 | 业务职责 | 来源 |
| --- | --- | --- | --- |
| ENTITY-01 | 用户账号与角色分配 | 识别登录主体及当前角色 | REQ-01 |
| ENTITY-02 | 授权范围与范围授权 | 限定账号可访问的数据边界 | REQ-01、REQ-02 |
| ENTITY-03 | 令牌撤销 | 使已撤销的当前令牌无法继续访问 | REQ-01，归纳自 `plan.md` 第 3 节 |
| ENTITY-04 | 数据来源与用途 | 按范围限定取得、留存与展示 | REQ-01、REQ-02、INV-01 |
| ENTITY-05 | 企业、岗位 | 标识发布描述的企业及岗位，支持疑似提示 | REQ-02、AC-20 |
| ENTITY-06 | 招聘发布与招聘需求 | 保存正式发布及其人数与能力要求 | REQ-02、INV-03 |
| ENTITY-07 | 来源证据与字段出处 | 支持逐条溯源和按字段授权 | REQ-02、INV-01 |
| ENTITY-08 | 可靠发布标识 | 确认同一次发布 | REQ-02、AC-19/20/26 |
| ENTITY-09 | 导入批次与导入行 | 记录预览、校验和正式结果 | REQ-02、AC-02/18 |
| ENTITY-10 | 字段差异与核验依据 | 保存拟更新字段及其核验 | REQ-02、AC-21/22 |
| ENTITY-11 | 成功文件记录 | 识别已成功文件并指向原结果 | REQ-02、INV-07 |
| ENTITY-12 | 批次列映射 | 保存每列的目标、确认与识别依据，供重传预览重用 | REQ-02、AC-27/28/30 |

### 实体关系清单

| 编号 | 关系与基数 | 来源 |
| --- | --- | --- |
| REL-01 | 一个账号可分配多个角色、获准访问多个范围。一个范围可授权给多个账号。一个账号可有零至多条令牌撤销记录。 | REQ-01 |
| REL-02 | 一个范围可有零至多个批次、发布及来源用途。一个来源可用于零至多个范围。合成环境中用户库与数据服务库使用相同范围 ID。 | REQ-01、REQ-02，假设 DB-A01 |
| REL-03 | 一个企业可有多个岗位，一个岗位可有多次发布，一次发布表达一组招聘需求。 | REQ-02、规格术语表 |
| REL-04 | 一个批次有零至多行。一行最多关联一个既有或本次生效的发布，可在成功时贡献一份来源证据。 | REQ-02、AC-02/18/26 |
| REL-05 | 一次已生效发布有一至多份同范围来源证据。每个有值正式业务字段指向该发布的一份来源证据。 | REQ-02、INV-01、AC-21/24 |
| REL-06 | 一次发布具有零至多个可靠标识。同一范围内每个可靠标识只对应一次发布，并由该发布的一份来源证据支持。 | REQ-02、INV-03、AC-19/20/26 |
| REL-07 | 一行可有多项字段差异。每项差异最多有一份当前核验，旧值有出处时关联其来源证据。 | REQ-02、AC-21/22/23 |
| REL-08 | 一个成功文件键对应一个成功批次。其他状态的批次没有成功文件键。 | REQ-02、INV-07、AC-19 |
| REL-09 | 一个批次包含零至多条列映射。每个源列序号在本批唯一，重名列可独立选择目标。 | REQ-02、AC-27/28 |

## 逻辑数据模型 (LDM)

### 命名与字段约定

表、字段使用单数英文名和小写下划线。表 ID 使用 `TABLE-*`，每个物理字段在下表分配唯一 `FIELD-*`，结构约束和索引见后文。除特别注明外，必填字段由写入方赋值且无数据库默认值，选填字段缺省为 `NULL`。`ID` 表示 `BIGINT` 正整数标识。标明自增的字段使用数据库生成，其余 ID 取已存在的主键或预置范围 ID。`UTC` 表示 `DATETIME(6)`，统一记录 UTC 时间。`精确文本` 表示 `utf8mb4`、`utf8mb4_0900_bin`，用于用户名、来源名称和区分大小写的受控代码。

### user_db

| 表 ID | 表名 | 主键 | 来源 |
| --- | --- | --- | --- |
| TABLE-01 | `user_account` | `id` | REQ-01 |
| TABLE-02 | `user_role` | `user_id, role_code` | REQ-01 |
| TABLE-03 | `auth_scope` | `id` | REQ-01 |
| TABLE-04 | `scope_grant` | `user_id, scope_id` | REQ-01 |
| TABLE-05 | `revoked_token` | `token_id` | 归纳（REQ-01、`plan.md` 第 3、4 节） |

| 字段 ID | 表.字段 | 类型 | 约束或默认值 | 含义 | 来源 |
| --- | --- | --- | --- | --- | --- |
| FIELD-01-01 | `user_account.id` | ID | PK，自增 | 登录主体 ID | 归纳（REQ-01） |
| FIELD-01-02 | `user_account.username` | `VARCHAR(191)` 精确文本 | 必填，唯一 | 预置登录名 | 归纳（REQ-01） |
| FIELD-01-03 | `user_account.password_hash` | `VARCHAR(255)` ASCII | 必填 | 存储含算法标识的凭据哈希 | 归纳（REQ-01、技术方案） |
| FIELD-01-04 | `user_account.status` | `VARCHAR(16)` 精确文本 | 必填，状态检查 | 当前账号状态 | REQ-01 |
| FIELD-02-01 | `user_role.user_id` | ID | PK、FK 至账号 | 被授予角色的账号 | REQ-01 |
| FIELD-02-02 | `user_role.role_code` | `VARCHAR(32)` 精确文本 | PK，枚举检查 | 规格角色代码 | REQ-01 |
| FIELD-03-01 | `auth_scope.id` | ID | PK，预置 | 跨服务共用的范围标识 | 归纳（REQ-01） |
| FIELD-03-02 | `auth_scope.label` | `VARCHAR(191)` | 必填 | 会话范围显示名称 | 归纳（REQ-01、技术方案） |
| FIELD-04-01 | `scope_grant.user_id` | ID | PK、FK 至账号 | 获准访问的账号 | REQ-01 |
| FIELD-04-02 | `scope_grant.scope_id` | ID | PK、FK 至范围 | 获准访问的范围 | REQ-01 |
| FIELD-05-01 | `revoked_token.token_id` | `VARBINARY(128)` | PK | 签发服务生成的 JWT `jti`，按字节精确匹配 | 归纳（REQ-01、技术方案） |
| FIELD-05-02 | `revoked_token.user_id` | ID | 必填，FK 至账号 | 被撤销令牌的主体 | 归纳（REQ-01、技术方案） |
| FIELD-05-03 | `revoked_token.expires_at` | UTC | 必填 | 令牌原到期时刻 | 归纳（REQ-01、技术方案） |

### data_db

| 表 ID | 表名 | 主键 | 来源 |
| --- | --- | --- | --- |
| TABLE-06 | `scope_control` | `scope_id` | 归纳（REQ-01/02、技术方案） |
| TABLE-07 | `source_channel` | `id` | REQ-02 |
| TABLE-08 | `scope_source_policy` | `scope_id, source_id` | REQ-01、REQ-02、INV-01 |
| TABLE-09 | `recruitment_publication` | `id` | REQ-02 |
| TABLE-10 | `import_batch` | `id` | REQ-02 |
| TABLE-11 | `import_row` | `scope_id, batch_id, row_number` | REQ-02 |
| TABLE-12 | `publication_source` | `id` | REQ-02、INV-01 |
| TABLE-13 | `publication_identifier` | `scope_id, kind, identifier_digest` | 归纳（REQ-02、INV-03） |
| TABLE-14 | `publication_field_source` | `scope_id, publication_id, field_code` | 归纳（REQ-02、INV-01） |
| TABLE-15 | `import_field_change` | `scope_id, batch_id, row_number, field_code` | REQ-02 |
| TABLE-16 | `successful_import` | `scope_id, file_digest, sheet_index` | 归纳（REQ-02、INV-07、技术方案） |
| TABLE-17 | `import_column_mapping` | `scope_id, batch_id, source_index` | REQ-02、AC-27/28/30 |

#### 范围、来源与正式发布

| 字段 ID | 表.字段 | 类型 | 约束或默认值 | 含义 | 来源 |
| --- | --- | --- | --- | --- | --- |
| FIELD-06-01 | `scope_control.scope_id` | ID | PK，预置 | 业务范围兼写入串行化控制行 | 归纳（REQ-01/02、技术方案） |
| FIELD-07-01 | `source_channel.id` | ID | PK，自增 | 来源渠道 ID | 归纳（REQ-02） |
| FIELD-07-02 | `source_channel.name` | `VARCHAR(191)` 精确文本 | 必填，唯一 | 模板中可识别的预置来源渠道名 | 归纳（REQ-02） |
| FIELD-08-01 | `scope_source_policy.scope_id` | ID | PK、FK 至范围控制 | 适用的数据范围 | REQ-01、REQ-02 |
| FIELD-08-02 | `scope_source_policy.source_id` | ID | PK、FK 至来源 | 适用的来源渠道 | REQ-02 |
| FIELD-08-03 | `scope_source_policy.can_acquire` | `TINYINT` | 必填，取 0 或 1，默认 0 | 是否可取得该来源数据以供人工导入 | REQ-02、INV-01 |
| FIELD-08-04 | `scope_source_policy.retain_fields` | `JSON` | 必填，字段代码数组 | 允许持久留存的字段 | REQ-02、INV-01 |
| FIELD-08-05 | `scope_source_policy.display_fields` | `JSON` | 必填，字段代码数组 | 允许本期授权分析员核验或查询的字段 | REQ-01、REQ-02、INV-01 |
| FIELD-09-01 | `recruitment_publication.id` | ID | PK，自增 | 正式招聘发布标识 | 归纳（REQ-02） |
| FIELD-09-02 | `recruitment_publication.scope_id` | ID | 必填，FK 至范围控制 | 所属授权范围 | REQ-01、REQ-02 |
| FIELD-09-03 | `recruitment_publication.company_name` | `LONGTEXT` | 必填，非空白 | 企业名称 | REQ-02 |
| FIELD-09-04 | `recruitment_publication.job_title` | `LONGTEXT` | 必填，非空白 | 岗位名称 | REQ-02 |
| FIELD-09-05 | `recruitment_publication.published_on` | `DATE` | 选填 | 原始发布日期 | REQ-02、AC-02 |
| FIELD-09-06 | `recruitment_publication.headcount` | `LONGTEXT` ASCII | 选填，正整数十进制文本 | 名额确数，保留输入精度 | REQ-02、AC-02/18 |
| FIELD-09-07 | `recruitment_publication.region` | `LONGTEXT` | 选填 | 来源给出的地区 | REQ-02 |
| FIELD-09-08 | `recruitment_publication.education` | `LONGTEXT` | 选填 | 来源给出的学历要求 | REQ-02、AC-21 |
| FIELD-09-09 | `recruitment_publication.experience` | `LONGTEXT` | 选填 | 来源给出的经验要求 | REQ-02 |
| FIELD-09-10 | `recruitment_publication.salary` | `LONGTEXT` | 选填 | 来源给出的薪资文本 | REQ-02 |
| FIELD-09-11 | `recruitment_publication.description_excerpt` | `LONGTEXT` | 选填 | 允许保存的脱敏岗位描述片段 | REQ-02、INV-01、AC-24 |
| FIELD-09-12 | `recruitment_publication.skill_requirements` | `LONGTEXT` | 选填 | 来源给出的技能要求 | REQ-02 |
| FIELD-09-13 | `recruitment_publication.tool_requirements` | `LONGTEXT` | 选填 | 来源给出的工具要求 | REQ-02 |
| FIELD-09-14 | `recruitment_publication.engineering_capabilities` | `LONGTEXT` | 选填 | 来源给出的工程能力要求 | REQ-02 |
| FIELD-09-15 | `recruitment_publication.effective_at` | UTC | 必填，首次生效后固定 | 人工导入发布列表的默认排序时间 | 归纳（REQ-02、排序评审） |
| FIELD-09-16 | `recruitment_publication.record_version` | `BIGINT` | 必填，默认 1，至少为 1 | 正式内容、身份或字段出处变化时递增 | 归纳（REQ-02、AC-23） |
| FIELD-09-17 | `recruitment_publication.name_digest` | `BINARY(32)` | 必填 | 同企业同岗位的候选查询摘要 | 归纳（REQ-02、AC-20） |
| FIELD-09-18 | `recruitment_publication.work_city` | `LONGTEXT` | 选填 | 工作城市，地区值能明确定位到城市时才可映射 | REQ-02、AC-29 |
| FIELD-09-19 | `recruitment_publication.industry_category` | `LONGTEXT` | 选填 | 来源明确提供的行业分类 | REQ-02、AC-29 |

#### 批次、行、来源证据和核验

| 字段 ID | 表.字段 | 类型 | 约束或默认值 | 含义 | 来源 |
| --- | --- | --- | --- | --- | --- |
| FIELD-10-01 | `import_batch.id` | ID | PK，自增 | 导入批次 ID | REQ-02 |
| FIELD-10-02 | `import_batch.scope_id` | ID | 必填，FK 至范围控制 | 本批的授权范围 | REQ-01、REQ-02 |
| FIELD-10-03 | `import_batch.uploaded_by` | ID | 必填，用户库主体 ID | 上传者 | 归纳（REQ-01/02） |
| FIELD-10-04 | `import_batch.file_digest` | `BINARY(32)` | 必填 | 原始字节 SHA-256，用于提交时复查成功文件 | 归纳（REQ-02、AC-19） |
| FIELD-10-05 | `import_batch.status` | `VARCHAR(20)` 精确文本 | 必填，状态检查 | 批次当前状态 | REQ-02、INV-07 |
| FIELD-10-06 | `import_batch.revision` | `BIGINT` | 必填，默认 1，至少为 1 | 批次的映射、预览及核验修订号 | 归纳（REQ-02、技术方案） |
| FIELD-10-07 | `import_batch.created_at` | UTC | 必填 | 批次创建时间 | 归纳（REQ-02、技术方案） |
| FIELD-10-08 | `import_batch.completed_at` | UTC | 选填，仅终态赋值 | 批次退回或生效时间 | 归纳（REQ-02、技术方案） |
| FIELD-10-09 | `import_batch.issues` | `JSON` | 必填，缺省写入空数组 | 模板或批次级受控问题 | REQ-02、AC-18/23 |
| FIELD-10-10 | `import_batch.file_name` | `TEXT` | 选填 | 获准的文件基本名，去除路径，历史未记录时为空 | REQ-02、AC-31 |
| FIELD-10-11 | `import_batch.processed_at` | UTC | 选填，新批次必写 | 最近一次有效处理的时间，终态取完成时间 | REQ-02、AC-31 |
| FIELD-11-01 | `import_row.scope_id` | ID | PK，参与批次和来源用途 FK | 行所属范围 | REQ-01、REQ-02 |
| FIELD-11-02 | `import_row.batch_id` | ID | PK，参与批次 FK | 所属批次 | REQ-02 |
| FIELD-11-03 | `import_row.row_number` | `INT UNSIGNED` | PK，至少为 2 | 文件逻辑行号 | REQ-02、AC-18 |
| FIELD-11-04 | `import_row.source_id` | ID | 选填，参与来源用途 FK | 已识别并获准的来源 | REQ-02、INV-01 |
| FIELD-11-05 | `import_row.obtained_at` | UTC | 选填 | 取得时间 | REQ-02、AC-02 |
| FIELD-11-06 | `import_row.source_publication_number` | `LONGTEXT` | 选填 | 获准的来源发布编号 | REQ-02 |
| FIELD-11-07 | `import_row.original_url` | `LONGTEXT` | 选填 | 获准的原始发布链接 | REQ-02 |
| FIELD-11-08 | `import_row.provenance` | `LONGTEXT` | 选填 | 获准的出处说明 | REQ-02、AC-02/20/24 |
| FIELD-11-09 | `import_row.publication_id` | ID | 选填，参与正式发布 FK | 预览已匹配或本批成功后关联的发布 | REQ-02 |
| FIELD-11-10 | `import_row.action` | `VARCHAR(8)` 精确文本 | 选填，枚举检查 | 预览或生效的行决策，无法决策时为空 | REQ-02、AC-18/19/21 |
| FIELD-11-11 | `import_row.fields` | `JSON` | 必填，缺省写入空对象 | 允许留存的已规范化业务字段 | REQ-02、INV-01 |
| FIELD-11-12 | `import_row.match_snapshot` | `JSON` | 选填，有效预览必填 | 标识命中、既有发布版本、候选集合 | 归纳（REQ-02、AC-23） |
| FIELD-11-13 | `import_row.issues` | `JSON` | 必填，缺省写入空数组 | 可定位到行的错误和警告 | REQ-02、AC-18/20/22/26 |
| FIELD-11-14 | `import_row.source_missing` | `TINYINT` | 必填，取 0 或 1，缺省 0 | 文件确实未填来源的范围内诊断标记。标记为 1 时来源 ID 为空，只用于授权展示受控行问题。旧行缺省 0，表示无法据此授权。 | REQ-02、INV-01、AC-18/25 |
| FIELD-11-15 | `import_row.missing_analysis_fields` | `JSON` | 选填，已评估时写数组 | 当批校验确认且获准留存的分析缺项代码，历史未评估为 NULL | REQ-02、AC-29 |
| FIELD-12-01 | `publication_source.id` | ID | PK，自增 | 正式来源证据 ID | 归纳（REQ-02） |
| FIELD-12-02 | `publication_source.scope_id` | ID | 必填，参与范围内 FK | 证据所属的授权范围 | REQ-01、REQ-02 |
| FIELD-12-03 | `publication_source.publication_id` | ID | 必填，参与发布 FK | 此证据所支持的正式发布 | REQ-02 |
| FIELD-12-04 | `publication_source.source_id` | ID | 必填，参与来源用途 FK | 取得此证据的渠道 | REQ-02 |
| FIELD-12-05 | `publication_source.batch_id` | ID | 必填，参与导入行 FK | 证据来自的批次 | REQ-02 |
| FIELD-12-06 | `publication_source.row_number` | `INT UNSIGNED` | 必填，参与导入行 FK | 证据来自的逻辑行号 | REQ-02 |
| FIELD-12-07 | `publication_source.obtained_at` | UTC | 选填 | 来源声明的取得时间，未提供时为空 | REQ-02、AC-02 |
| FIELD-12-08 | `publication_source.source_publication_number` | `LONGTEXT` | 选填 | 获准的来源发布编号 | REQ-02 |
| FIELD-12-09 | `publication_source.original_url` | `LONGTEXT` | 选填 | 获准的原始发布链接 | REQ-02 |
| FIELD-12-10 | `publication_source.provenance` | `LONGTEXT` | 选填 | 获准的出处说明 | REQ-02、AC-02/20/24 |
| FIELD-13-01 | `publication_identifier.scope_id` | ID | PK，参与证据 FK | 标识的唯一性范围 | REQ-02、INV-03 |
| FIELD-13-02 | `publication_identifier.kind` | `VARCHAR(16)` 精确文本 | PK，枚举检查 | 来源发布编号或原始链接 | REQ-02 |
| FIELD-13-03 | `publication_identifier.identifier_digest` | `BINARY(32)` | PK | 按标识类别计算的规范值摘要 | 归纳（REQ-02、INV-03） |
| FIELD-13-04 | `publication_identifier.publication_id` | ID | 必填，参与证据 FK | 可靠标识解析到的发布 | REQ-02 |
| FIELD-13-05 | `publication_identifier.evidence_id` | ID | 必填，参与证据 FK | 用于精确比对的证据 | 归纳（REQ-02、INV-01） |
| FIELD-14-01 | `publication_field_source.scope_id` | ID | PK，参与证据 FK | 字段所属范围 | REQ-01、REQ-02 |
| FIELD-14-02 | `publication_field_source.publication_id` | ID | PK，参与证据 FK | 字段所属发布 | REQ-02 |
| FIELD-14-03 | `publication_field_source.field_code` | `VARCHAR(32)` 精确文本 | PK，正式字段代码 | 当前有值字段 | 归纳（REQ-02、INV-01） |
| FIELD-14-04 | `publication_field_source.evidence_id` | ID | 必填，参与证据 FK | 支持当前字段值的证据 | 归纳（REQ-02、INV-01） |
| FIELD-15-01 | `import_field_change.scope_id` | ID | PK，参与导入行及旧值出处 FK | 差异所属范围 | REQ-01、REQ-02 |
| FIELD-15-02 | `import_field_change.batch_id` | ID | PK，参与导入行 FK | 预览所属批次 ID | REQ-02 |
| FIELD-15-03 | `import_field_change.row_number` | `INT UNSIGNED` | PK，参与导入行 FK | 提出变更的行号 | REQ-02、AC-21/22 |
| FIELD-15-04 | `import_field_change.field_code` | `VARCHAR(32)` 精确文本 | PK，正式字段代码 | 拟更新字段 | REQ-02、AC-21/22 |
| FIELD-15-05 | `import_field_change.previous_value` | `LONGTEXT` | 选填 | 预览时的旧值，按字段规范编码 | REQ-02、AC-21 |
| FIELD-15-06 | `import_field_change.proposed_value` | `LONGTEXT` | 必填，非空白 | 拟更新的非空值，按字段规范编码 | REQ-02、AC-21 |
| FIELD-15-07 | `import_field_change.previous_evidence_id` | ID | 选填，参与旧值出处 FK | 旧值的正式来源证据，随快照固定 | 归纳（REQ-02、INV-01、AC-21/24） |
| FIELD-15-08 | `import_field_change.basis` | `LONGTEXT` | 选填，已核验时必填 | 获准保存的核验依据 | REQ-02、AC-21 |
| FIELD-15-09 | `import_field_change.confirmed_by` | ID | 选填，已核验时必填 | 用户库的核验主体 ID | REQ-02、AC-21 |
| FIELD-15-10 | `import_field_change.confirmed_at` | UTC | 选填，已核验时必填 | 服务端记录的核验时间 | REQ-02、AC-21 |
| FIELD-16-01 | `successful_import.scope_id` | ID | PK，参与批次 FK | 文件幂等的授权范围 | REQ-02、AC-19 |
| FIELD-16-02 | `successful_import.file_digest` | `BINARY(32)` | PK，参与批次 FK | 成功文件的原始字节摘要 | 归纳（REQ-02、AC-19） |
| FIELD-16-03 | `successful_import.batch_id` | ID | 必填，参与批次 FK，范围内唯一 | 已生效的原批次 ID | REQ-02、AC-19 |
| FIELD-16-04 | `successful_import.sheet_index` | INT UNSIGNED | PK，默认 0 | 取自原批次 `import_batch.sheet_index`；多工作表按零基索引区分 | AC-38 |
| FIELD-17-01 | `import_column_mapping.scope_id` | ID | PK，参与批次 FK | 所属授权范围 | REQ-01/02 |
| FIELD-17-02 | `import_column_mapping.batch_id` | ID | PK，参与批次 FK | 文件所属批次 | REQ-02 |
| FIELD-17-03 | `import_column_mapping.source_index` | `INT UNSIGNED` | PK，至少为 1 | 原文件内的列位置 | REQ-02、AC-27 |
| FIELD-17-04 | `import_column_mapping.source_name` | `TEXT` | 选填 | 获准留存的源表头，受限列仍按位置定位 | REQ-02、INV-01 |
| FIELD-17-05 | `import_column_mapping.target_field` | `VARCHAR(32)` 精确文本 | 选填 | 正式业务字段或模板来源字段的代码，未匹配为空 | REQ-02、AC-27/28 |
| FIELD-17-06 | `import_column_mapping.match_method` | `VARCHAR(16)` 精确文本 | 必填，枚举检查 | 同名预填、人工选择或未匹配 | REQ-02、AC-27 |
| FIELD-17-07 | `import_column_mapping.confirmed` | `TINYINT` | 必填，0 或 1，默认 0 | 分析员是否已保存本列选择，允许明确跳过可选列 | REQ-02、AC-27/28 |
| FIELD-17-08 | `import_column_mapping.identity_basis` | `TEXT` | 选填 | 岗位编码映射为单次发布编号时须有获准且可核对的识别依据 | REQ-02 |
| FIELD-17-09 | `import_column_mapping.samples` | `JSON` | 必填，缺省写入空数组 | 按来源标记的获准脱敏示例 | REQ-01/02、AC-24/27 |

#### 索引设计

列表使用既有 `page`、`size` 分页，先按范围和可见条件过滤，再计数和分页。批次头、发布详情和会话均通过键查找。按批次查询行时不单独添加行号索引，其主键顺序已满足排序。[技术方案查询契约](./plan.md#3-前后端边界与-api-契约)

| 索引 ID | 表.索引名 | 字段及顺序 | 类型 | 查询或约束依据 | 来源 |
| --- | --- | --- | --- | --- | --- |
| INDEX-01 | 各表.`PRIMARY` | 各表声明的主键 | 主键 | 账号、角色、令牌、授权和业务对象定位，批次行升序、差异查询、可靠标识与成功文件唯一 | REQ-01、REQ-02，见 CONSTRAINT-01 |
| INDEX-02 | `user_account.uk_user_account_username` | `username` | 唯一 | 登录名查找及预置唯一性 | 归纳（REQ-01） |
| INDEX-03 | `source_channel.uk_source_channel_name` | `name` | 唯一 | 模板来源名精确匹配 | 归纳（REQ-02） |
| INDEX-04 | `recruitment_publication.uk_publication_scope_id` | `scope_id, id` | 复合唯一 | 同范围发布详情及外键父键 | 归纳（REQ-01/02） |
| INDEX-05 | `recruitment_publication.ix_publication_scope_effective` | `scope_id, effective_at DESC, id DESC` | 复合 | 范围内发布列表及固定次序 | 归纳（REQ-02、排序评审） |
| INDEX-06 | `recruitment_publication.ix_publication_scope_names` | `scope_id, name_digest` | 复合 | 同企业同岗位候选，命中后完整名称复核 | REQ-02、AC-20 |
| INDEX-07 | `import_batch.uk_import_batch_scope_id` | `scope_id, id` | 复合唯一 | 范围内批次详情及批次行父键 | 归纳（REQ-01/02） |
| INDEX-08 | `import_batch.uk_import_batch_file` | `scope_id, id, file_digest` | 复合唯一 | 成功文件与引用批次的摘要一致 | 归纳（REQ-02、AC-19） |
| INDEX-09 | `import_batch.ix_import_batch_scope_created` | `scope_id, created_at DESC, id DESC` | 复合 | 范围内批次列表及固定次序 | 归纳（REQ-02、技术方案） |
| INDEX-10 | `publication_source.uk_publication_source_scope_id` | `scope_id, id` | 复合唯一 | 批次差异旧值出处的同范围父键 | 归纳（REQ-01/02、AC-21） |
| INDEX-11 | `publication_source.uk_publication_source_evidence` | `scope_id, publication_id, id` | 复合唯一 | 读取发布的来源证据及约束标识、字段出处 | 归纳（REQ-02、AC-02/21/24） |
| INDEX-12 | `publication_source.uk_publication_source_row` | `scope_id, batch_id, row_number` | 复合唯一 | 批次行关联正式来源、每行至多一份证据 | 归纳（REQ-02、AC-02） |
| INDEX-13 | `successful_import.uk_successful_import_batch` | `scope_id, batch_id` | 复合唯一 | 一个批次至多登记一个成功文件 | 归纳（REQ-02、AC-19） |
| INDEX-14 | `scope_grant.ix_scope_grant_scope` | `scope_id` | 普通 | 访问授权到范围的子端外键 | 归纳（REQ-01） |
| INDEX-15 | `revoked_token.ix_revoked_token_user` | `user_id` | 普通 | 撤销记录到账号的子端外键 | 归纳（REQ-01） |
| INDEX-16 | `scope_source_policy.ix_scope_source_policy_source` | `source_id` | 普通 | 范围用途到来源的子端外键 | 归纳（REQ-01/02） |
| INDEX-17 | `import_row.ix_import_row_policy` | `scope_id, source_id` | 复合 | 行到同范围来源用途的子端外键 | 归纳（REQ-01/02） |
| INDEX-18 | `import_row.ix_import_row_publication` | `scope_id, publication_id` | 复合 | 行到同范围发布的子端外键 | 归纳（REQ-02） |
| INDEX-19 | `publication_source.ix_publication_source_policy` | `scope_id, source_id` | 复合 | 证据到同范围来源用途的子端外键 | 归纳（REQ-01/02） |
| INDEX-20 | `publication_identifier.ix_publication_identifier_evidence` | `scope_id, publication_id, evidence_id` | 复合 | 标识到同发布证据的子端外键 | 归纳（REQ-02） |
| INDEX-21 | `publication_field_source.ix_publication_field_source_evidence` | `scope_id, publication_id, evidence_id` | 复合 | 字段到同发布证据的子端外键 | 归纳（REQ-02） |
| INDEX-22 | `import_field_change.ix_import_field_change_previous_evidence` | `scope_id, previous_evidence_id` | 复合 | 旧值到同范围证据的子端外键 | 归纳（REQ-02） |
| INDEX-23 | `successful_import.ix_successful_import_batch_file` | `scope_id, batch_id, file_digest` | 复合 | 成功键到同范围、同摘要批次的子端外键 | 归纳（REQ-02） |

已列索引覆盖 LDM 外键的子端左前缀。审批、审计、统计和归档查询索引待对应里程碑及查询模式确认。[MySQL 8.4 外键索引](https://dev.mysql.com/doc/refman/8.4/en/create-table-foreign-keys.html)

## 数据完整性约束

### 数据库约束

| 约束 ID | 约束 | 规则 | 来源 |
| --- | --- | --- | --- |
| CONSTRAINT-01 | 各表主键 | 按 LDM 主键唯一标识记录，复合键字段均必填。可靠标识键和成功文件键以授权范围为首列。 | REQ-01、REQ-02、INV-03/07 |
| CONSTRAINT-02 | 业务及引用唯一键 | 按 INDEX-02 至 INDEX-04、INDEX-07/08、INDEX-10 至 INDEX-13 执行唯一性。成功文件引用范围、批次、摘要三者一致，正式来源每批次行至多一份。 | REQ-01、REQ-02、AC-19/20 |
| CONSTRAINT-03 | 单库外键 | 按下表约束父子记录及范围一致性。父键更新和删除采用限制语义。 | REQ-01、REQ-02、INV-01/07 |
| CONSTRAINT-04 | 正式数值和证据检查 | 企业名称与岗位名称非空白，人数为空或规范的正整数十进制文本。来源的取得时间、链接、出处均可为空，文件批次和行号用于追溯。发布版本和批次修订号至少为 1，导入逻辑行号至少为 2。 | REQ-02、AC-02/18/20/23 |
| CONSTRAINT-05 | 状态和字段检查 | 批次、行决策、标识类别、账号、角色和字段代码符合数据字典。批次状态为终态时结束时间必填，其他状态为空。核验依据、核验人、核验时间全部为空或全部有值，核验依据及拟更新值有值时须非空白。 | REQ-01、REQ-02、AC-21/22 |
| CONSTRAINT-06 | 来源用途与受控载荷 | 取得许可限 0 或 1。用途配置、行字段、快照、问题等 JSON 按约定容器类型和字段代码校验。内容级白名单、脱敏和来源对齐由写入事务校验。 | REQ-01、REQ-02、INV-01、AC-24/25 |

| 库 | 子表及字段 | 父表及字段 |
| --- | --- | --- |
| user_db | `user_role(user_id)` | `user_account(id)` |
| user_db | `scope_grant(user_id)`、`revoked_token(user_id)` | `user_account(id)` |
| user_db | `scope_grant(scope_id)` | `auth_scope(id)` |
| data_db | `scope_source_policy(scope_id)`、`recruitment_publication(scope_id)`、`import_batch(scope_id)` | `scope_control(scope_id)` |
| data_db | `scope_source_policy(source_id)` | `source_channel(id)` |
| data_db | `import_row(scope_id,batch_id)` | `import_batch(scope_id,id)` |
| data_db | `import_column_mapping(scope_id,batch_id)` | `import_batch(scope_id,id)` |
| data_db | `import_row(scope_id,source_id)`、`publication_source(scope_id,source_id)` | `scope_source_policy(scope_id,source_id)` |
| data_db | `import_row(scope_id,publication_id)`、`publication_source(scope_id,publication_id)` | `recruitment_publication(scope_id,id)` |
| data_db | `publication_source(scope_id,batch_id,row_number)`、`import_field_change(scope_id,batch_id,row_number)` | `import_row(scope_id,batch_id,row_number)` |
| data_db | `publication_identifier(scope_id,publication_id,evidence_id)`、`publication_field_source(scope_id,publication_id,evidence_id)` | `publication_source(scope_id,publication_id,id)` |
| data_db | `import_field_change(scope_id,previous_evidence_id)` | `publication_source(scope_id,id)` |
| data_db | `successful_import(scope_id,batch_id,file_digest)` | `import_batch(scope_id,id,file_digest)` |

来源与正式发布的可空行外键允许记录合法的未匹配项及受控错误。数据库检查覆盖行内可判断的规则。跨记录状态、字段出处完整性、预览与来源用途复核由数据服务在同一事务内执行。采用上述数据库约束与事务校验组合，触发器暂无。跨库用户和范围 ID 通过预置数据校验、用户服务实时授权及本地范围行共同验证。授权依赖故障和任一边缺少范围记录时拒绝写入。后续身份同步的漂移风险见 DB-O02。[MySQL 8.4 检查约束](https://dev.mysql.com/doc/refman/8.4/en/create-table-check-constraints.html)

### 业务规则与事务

| 约束 ID | 规则与一致性责任 | 来源 |
| --- | --- | --- |
| CONSTRAINT-07 | **导入校验和身份判定。** 持久化前验证允许留存的必填字段、日期、人数和来源，任一无效行阻断整批。分别比对同来源发布编号和原始链接，命中后核对完整规范值。双标识指向不同发布时整批退回并定位两个标识。相同摘要但完整值不同视为显式冲突。两类标识均缺失但有出处时可以新增。同企业同岗位仅产生疑似提示。 | REQ-02、INV-03/07、AC-18/20/26、B3 |
| CONSTRAINT-08 | **同批及跨文件重复。** 同批共享可靠标识或命中同一正式发布的行归入同组，包含经其他行连接的情况。同组关联多个既有发布或存在业务字段差异时定位冲突行与字段，整批退回。同组内容一致时以最早逻辑行为业务决策代表，其余行跳过业务写入并保留获准来源。另一个文件匹配已发布数据且非空输入与当前值一致时跳过业务写入。整批成功时可补充获准证据及其支持的新可靠标识。 | REQ-02、INV-03/07、AC-19/20/26，归纳（同批归组与代表行） |
| CONSTRAINT-09 | **核验和字段出处。** 仅比较获准的非空输入业务字段。旧空新有也产生差异，输入空白时保留原值和出处。每项差异的旧值出处来自同一正式发布，拟更新值来自该导入行。核验由获准分析员填写，绑定批次、行和字段，修订号随核验集合变更递增。缺少核验时整批退回。已核验值和字段出处在成功时一并生效。 | REQ-02、AC-21/22、B3 |
| CONSTRAINT-10 | **预览和提交顺序。** 解析及字节摘要计算在事务外。预览、核验及提交使用 `READ COMMITTED`，先按主键锁住已存在的 `scope_control` 行，涉及已有批次时再锁批次。所有影响发布、发布标识及来源用途的本期写入沿用范围锁。提交在锁内复核用户授权及来源用途后先查成功键，再对其余请求检查客户端修订号、行校验、核验及匹配快照。命中或未命中状态、身份归属、相关发布版本或候选集合改变时，返回预览过期并整批退回。仅客户端修订落后时，返回修订冲突，批次可刷新后继续核对。 | REQ-01、REQ-02、INV-07、AC-19/22/23/25，假设 DB-A01/02 |
| CONSTRAINT-11 | **状态、原子性及重试。** 映射齐备后逐行校验出错进入 `REJECTED`，无差异或核验齐全进入 `READY`，其余有效预览进入 `REVIEW_REQUIRED`。后两者可随核验完整性互转。授权和事务内复核通过后，正式发布、证据、标识、字段出处、业务行结果、成功文件键及 `COMMITTED` 同事务生效。业务退回在正式写入前保存受控结果。死锁、锁等待超时或其他意外写入失败回滚整笔事务，保留先前独立事务已提交的预览与核验。响应丢失后在当前授权下返回同文件原成功结果，更正或重新预览新建批次。 | REQ-02、INV-07、AC-18/19/21/22/23/26 |
| CONSTRAINT-12 | **留存和授权投影。** 取得权校验、允许留存字段和脱敏处理先于写入。可靠标识和匹配快照只使用获准留存的来源标识。裁剪后必需的发布或证据字段不足时，相关行须退回校验结果。创建正式发布时为每个有值字段记录一个同发布来源，更新时只改已确认值及其出处。查询使用当前角色、范围及相应的来源用途过滤发布、来源、批次行、字段差异和核验。旧值以旧来源策略判断，拟更新值和核验内容按输入来源和涉及的旧来源限制判断。无法查看核验所需信息时拒绝相关核验或提交。错误仅保留可披露代码、字段、行号及受控消息。 | REQ-01、REQ-02、INV-01、AC-24/25 |
| CONSTRAINT-13 | **列映射。** 按批次与源列位置保存整组选择，父键由 INDEX-07 提供，子端外键由映射主键 INDEX-01 的左前缀覆盖。检查列序号、匹配方式、确认标记及目标代码。在范围锁、批次锁内复核操作权限和修订号，保存时检查列位置属于该文件，岗位编码映射到发布编号时核对识别依据。`source_index` 从 1 起，重名列按位置区分，多个 NULL 目标允许跳过。在替换旧选择前检查整组中每个非空目标仅关联一列。重复目标返回 `422 DUPLICATE_TARGET_MAPPING`，`issues[]` 逐项给出冲突列 `sourceIndex` 与目标 `field`。拒绝时原映射、修订号和预览资格保持原值。保留一列后可正常保存。 | REQ-01/02、AC-27/28 |
| CONSTRAINT-14 | **重建预览。** 实质修改映射时原子递增修订号、清除失效示例、撤销旧预览的提交资格，状态转为待校验。锁内保留上一预览供比对，重建时在替换旧行和差异前逐项比较发布身份、行号、字段、旧值、拟更新值和出处。出处包括旧值证据和本行拟更新值的来源渠道、取得时间、来源编号、链接及出处说明。六项均可核对且一致才沿用核验人、时间及依据。新预览、核验关联、状态及修订号在同一事务生效。 | REQ-02、AC-23/30 |
| CONSTRAINT-15 | **分析缺项。** 校验时依字段字典保存当批行缺项。入库规则通过的新记录即使缺少分析字段也可提交。成功即完成导入，后续分析状态独立记录。 | REQ-02、AC-29/31 |

**分步导入与错误反馈。** 上传有界解析后核对授权。已成功的同范围文件返回原结果，其余新批次从 `MAPPING_REQUIRED` 开始。保存整批选择后进入 `PENDING_VALIDATION`。预览须重传同一文件并携带当前修订号。事务外复算原始字节摘要，锁内复核映射、授权与修订号，再逐行校验。按以下条件记录结果。

| 条件 | 响应与批次结果 |
| --- | --- |
| 缺少必需映射 | `422 MISSING_REQUIRED_MAPPING`。指出企业、岗位、来源渠道、取得时间或链接／出处组合中的缺项，行号为空，保留待校验批次供修正。 |
| 映射齐备，行缺必填值 | 返回带行号、字段及原因的 `422`，整批退回。 |
| 重传摘要不符 | `409 FILE_MISMATCH`，保留当前批次与映射，提示重选原文件。 |
| 提交时修订号已落后 | `409 BATCH_REVISION_CONFLICT`，刷新到当前批次。 |
| 当前修订尚无可提交预览 | `409 PREVIEW_REQUIRED`，先保存映射并生成预览。 |
| 预览后正式数据或身份发生变化 | `409 PREVIEW_STALE`，按 CONSTRAINT-10 退回旧预览对应批次。 |

最近任务的 `fileName` 取获准展示的文件基本名，`processedAt` 取最近处理时间。批次创建、首次保存映射、实质改映射、生成预览及保存核验时更新最近处理时间，成功或退回时与完成时间一致。列表保持按创建时间和批次 ID 倒序（INDEX-09）。

发布版本在正式业务字段、可靠标识归属或正式字段出处改变时递增。添加同内容证据、且相关身份及字段出处均保持原值时，发布版本保持原值。按授权过滤后派生结果计数。活动预览计数描述候选，成功计数描述实际行结果，退回批次的新增、更新和跳过生效数均为零。原成功结果重放沿用当前可见性校验。

T034–T037 按可见行开放批次。行须有当前允许展示的留存内容或受控问题。只有预览在裁剪前确认来源渠道缺失时，才能以 `source_missing = 1` 通过范围授权展示行诊断。来源已识别但未获准留存标识的行使用 0。已生成结果的批次须包含可见行，或有可披露的文件级诊断。待映射、待校验且尚无可见结果行时，仅创建人凭当前有效操作及范围授权进入本批工作页。旧预览失效后只开放当前映射工作数据。批次回执、查询和计数采用相同判定。

MySQL 锁等待超时可能只回滚当前语句。失败路径须明确结束整笔事务，避免部分正式数据或成功文件记录残留。预览未命中的标识在控制锁内重新查询，唯一键和控制行锁分别保障行级唯一性及范围内的事务顺序。[MySQL 8.4 加锁读](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html) · [MySQL 8.4 InnoDB 错误处理](https://dev.mysql.com/doc/refman/8.4/en/innodb-error-handling.html)

## 数据字典

### 表与字段

LDM 字段表是全部 17 张表及物理字段的字典，定义类型、是否可空、默认值、业务含义和来源。下表补充跨表代码及字段格式。

| 代码或数据项 | 取值及格式 | 适用字段或位置 |
| --- | --- | --- |
| 账号状态 | `ACTIVE` 启用，`DISABLED` 停用。 | `user_account.status` |
| 角色代码 | `SYSTEM_ADMIN` 系统管理员，`AUDITOR` 审计员，`PROGRAM_LEAD` 专业负责人，`TEACHER` 教师，`DATA_ANALYST` 数据分析员。当前导入操作要求数据分析员角色及相应范围。 | `user_role.role_code` |
| 批次状态 | `MAPPING_REQUIRED` 待确认映射，`PENDING_VALIDATION` 待校验，`REVIEW_REQUIRED` 待核验，`READY` 可提交，`REJECTED` 整批退回，`COMMITTED` 已生效。 | `import_batch.status` |
| 行决策 | `INSERT` 新增，`UPDATE` 更新，`SKIP` 跳过，空值表示暂无有效决策。 | `import_row.action` |
| 标识类别 | `SOURCE_NUMBER` 同来源编号，`ORIGINAL_URL` 原始发布链接。 | `publication_identifier.kind`、预览快照 |
| 正式业务字段代码 | `companyName`、`jobTitle`、`publishedOn`、`headcount`、`region`、`education`、`experience`、`salary`、`descriptionExcerpt`、`skillRequirements`、`toolRequirements`、`engineeringCapabilities`。以上依次对应 FIELD-09-03 至 FIELD-09-14。另含 `workCity`、`industryCategory`，对应 FIELD-09-18、FIELD-09-19。全部正式字段参与授权投影、差异核验及逐字段出处记录。 | 字段出处、字段差异、导入行字段、来源用途 |
| 来源和核验字段代码 | `sourceChannel`、`obtainedAt`、`sourcePublicationNumber`、`originalUrl`、`provenance`、`confirmationBasis`。`confirmationBasis` 控制核验依据的留存和展示。 | 来源用途、来源字段和诊断 |
| 映射方式与目标 | `SAME_NAME` 同名、`MANUAL` 人工、`UNMATCHED` 未匹配。未匹配时目标为空。可选目标为正式业务字段及五个模板来源字段，核验依据由核验步骤填写。 | 批次列映射 |
| 标识、修订号与行号 | 传输 DTO 使用十进制字符串表示数值型 ID 与修订号。行号为整数，表头占第 1 行，CSV 引号内的换行属于同一逻辑行。 | ID、`revision`、`row_number` |
| 时间和日期 | 取得时间输入为带偏移 ISO 8601，按 UTC 存储，接口返回带偏移时间。合成验收的时间精度为微秒以内。原始发布日期使用日历日期 `YYYY-MM-DD`，Excel 日期单元格按模板约定转换。未知日期为 `NULL`。 | UTC 时间字段、`published_on` |
| 招聘人数和差异值 | 已知人数规范化为仅含 ASCII 十进制数字的正整数字符串，去除前导零，首位为 1–9。精确长整数用 Excel 文本单元格。未知人数为 `NULL`。差异值复用对应字段的规范形式，日期用 ISO 日期、人数用十进制字符串。 | `headcount`、行字段、`previous_value`、`proposed_value` |
| 发布标识与名称 | 合成样本去除首尾空白后精确比较，保留大小写及链接查询参数。来源编号的摘要输入为来源 ID 的十进制文本与规范编号，链接的摘要输入为规范链接。名称摘要输入为规范企业名称与岗位名称。摘要输入各部分采用 UTF-8，以四字节无符号大端字节长度为前缀，顺序拼接后计算 SHA-256。命中摘要后复核完整值。 | `identifier_digest`、`name_digest` 及其来源字段 |
| 文件摘要 | 对原始文件字节计算 SHA-256，以 32 原始字节存储。同一字节文件的唯一性判定依赖摘要抗碰撞。 | `import_batch.file_digest`、`successful_import.file_digest` |

### 受控 JSON 字段

| 存储位置 | 结构与数据边界 | 来源 |
| --- | --- | --- |
| `scope_source_policy.retain_fields`、`display_fields` | 正式业务字段代码与来源和核验字段代码构成的去重字符串数组，空数组表示未许可相关字段。取得、留存与展示分别判断。 | REQ-01、REQ-02、INV-01 |
| `import_row.fields` | 键限正式业务字段代码，值使用获准的规范字段内容。缺失或裁剪的字段可省略。人数与日期以字符串表达，未知值在查询映射为 `null`。岗位描述只保存获准脱敏片段。 | REQ-02、AC-02/18/24 |
| `import_column_mapping.samples` | 每项含同范围来源 ID 和当前目标下可留存、可展示的脱敏值。写入时逐项核验来源和用途，读取时按当前权限过滤后仅返回值列表。来源或用途未确定时返回空数组。 | REQ-01/02、AC-24/25/27 |
| `import_row.missing_analysis_fields` | 按 `workCity`、`industryCategory`、`skillRequirements`、`publishedOn` 顺序记录实际缺少的目标键。依据当批映射和可判断的输入生成，权限裁剪导致的不可见值不得标记为缺项。读取时再过滤，通过 `missingAnalysisFields[]` 仅返回当前可见的真实缺项。已评估且无缺项时存空数组。 | REQ-02、AC-29 |
| `import_row.match_snapshot` | 对每个获准的输入标识记录类别、摘要与命中的发布 ID，未命中记录空 ID。另保存可用于本次预览的发布 ID、记录版本及同名候选 ID 集合，用于在锁内比较。候选提示使用当前调用方可见的候选。标识原值从行来源字段读取。快照由服务端使用。 | REQ-02、AC-19/20/23/24/25 |
| `import_batch.issues`、`import_row.issues` | 问题条目含级别 `ERROR` 或 `WARNING`、稳定代码、可选字段代码及受控消息。行级条目的行号由所属行获得。同批冲突在关联行分别记录。错误示例 `INVALID_FIELD`、`MISSING_PROVENANCE`、`DUPLICATE_CONTENT_CONFLICT`、`UNCONFIRMED_UPDATE`。警告示例 `POSSIBLE_DUPLICATE`、`MISSING_PUBLICATION_IDENTIFIERS`。 | REQ-02、AC-18/20/22/24/26、技术方案 |

库端使用严格的 SQL 模式及合法日期约束，写入前验证格式、规范值和长度，超出解析或存储边界时产生显式错误。JSON 只接收允许的键和值。摘要、快照、身份凭据和内部策略字段均属于服务端数据。

## 非功能需求

| 项目 | 本期要求 | 待确认 |
| --- | --- | --- |
| 性能 | 导入有界处理，批次、行及发布列表使用稳定分页。已知查询按 LDM 索引验证。在范围行上串行复核和写入，控制事务时长并显式处理锁等待失败。 | 文件大小和行数上限、并发量、查询时延、吞吐及容量，见 O-05、B4。 |
| 扩展性 | 使用授权范围与服务归属隔离写入。本期采用普通 InnoDB 表及本地约束。 | 后续跨范围归属、分析维度、真实规模下的扩展决策，见 O-02、B2/B4。 |
| 安全性 | 登录秘密只保存凭据哈希，令牌撤销只保存必要标识。敏感内容在入库前裁剪和脱敏，查询时按角色、范围和当前源用途投影，内部标识及隐藏字段也受可见性限制。库访问权限按所属服务配置。 | 生产身份对接、真实来源及安全验收细则，见 O-01/O-04、B1/B2。 |
| 可用性 | 授权依赖错误或数据库异常以明确失败反馈，保持正式数据与成功键一致。 | 可用性指标和恢复边界，见 O-05、B4。 |

## 数据生命周期管理

| 数据 | 产生与使用 | 保留、归档和删除边界 |
| --- | --- | --- |
| 上传原文件、未经裁剪的解析内容 | 只在当前有界解析处理中使用。 | 文件处理结束后释放暂存。持久数据库、日志及结果只保存获准内容和所需摘要。 |
| 本批映射和示例 | 上传保存获准文件基本名、摘要、列元数据。只在来源与字段用途已核定时保留必要的脱敏示例。 | 重传后重新检查取得、留存、展示许可。改映射时清除已失效示例。映射随批次管理，保留期限见 DB-O03。 |
| 活动预览、退回批次 | 活动预览支持逐行核对。退回结果可查询。正式数据变动可使预览过期。 | 合成验收按数据变化判定过期。额外时间上限、退回结果与未用预览的保留期限待确认。 |
| 成功批次、成功文件键、字段核验 | 支持原结果重放、正式来源回溯及字段更新核对。 | 成功键与可查询的批次结果同步评估保留。归档或删除前保留对原结果及仍在使用的正式出处的访问能力，并先裁决清理后的文件幂等行为。 |
| 正式发布、可靠标识、来源与字段出处 | 已成功导入后供授权用户核对。 | 来源许可变更立即纳入当前访问复核。授权失效后的保留、归档或删除按获准用途和学校规则确定。设计无自动清理期限，真实数据启用前需确认删除和证据依赖处置。 |
| 令牌撤销记录 | 从登出起阻止该令牌在剩余有效期内使用。 | 至少保留到令牌原到期时刻。到期后的清理口径随身份运维要求确认。 |
| 备份与恢复需求边界 | 用户与数据服务分别负责各自库的数据范围和授权敏感性核对。恢复要求应覆盖正式发布、来源、批次结果及成功键的一致性边界。 | 备份与恢复的目标、期限、审批和运维责任待确认，见规格交付阶段待确认项及 O-05。 |

### 从 V006 增量迁移

在数据服务 V006 之后追加 MySQL 迁移，建立 TABLE-17 及其主外键，扩展批次状态检查为六种状态，同时保留结束时间仅适用于终态的检查。追加文件名、处理时间、两个分析字段及行缺项字段。新批次创建时写入处理时间，历史文件名未知时返回 `null`，显示“未记录”。历史处理时间优先取已有完成时间，再取创建时间。

保留已提交和退回批次的状态、行结果、核验与原成功文件键。缺少已确认映射的历史待提交预览须重选原文件，从映射步骤重新开始。历史行的缺项字段初始为 NULL，仅在原批次的可用证据足以区分真实缺失与裁剪时生成已知缺项。接口仅返回可证实且获准的项。迁移验收以旧数据核对终态可读、幂等重放和旧预览禁提。

## 外部依赖与集成

| 依赖 | 交互对象 | 同步及一致性边界 | 来源 |
| --- | --- | --- | --- |
| 用户服务 | 内部授权接口，主体、当前角色和范围判断 | 合成环境两库预置相同范围 ID。数据服务实时判权，以最终授权校验时点为本次写入准入，按本地范围锁串行化源用途变更。用户服务不参与导入数据写事务。 | REQ-01、REQ-02、AC-25、技术方案 B2 |
| 招聘数据渠道 | 人工上传模板、来源渠道、取得时间及获准出处 | 本期通过文件接收合成样本，通过预置用途评估可留存字段。真实来源待逐渠道确认用途及样本。原始链接提供溯源定位，文件处理无需访问外部渠道。 | REQ-02、INV-01、O-01/O-02 |
| AI 服务与课程服务 | 后续获准的岗位文本、来源证据以及课程资料 | 当前人工导入无跨库业务数据同步。后续先裁决可共享的数据对象、授权用途与一致性要求。 | REQ-05/06/07、O-01/O-03/O-04 |

### CnOpenData 上市公司招聘分表的合成验收

X 及 B、C、E 的企业精确／模糊匹配分表提供不同源列。下列示例用合成值验证映射。各样例补充获准来源渠道、实际取得时间和可回查的逐行出处。真实交付启用前确认招聘主体、字段含义、来源许可和记录定位方法。[CnOpenData 公开字段目录](https://www.cnopendata.com/data/m/labour%26recruit/chinese-listed-companies-onlinerect.html)

| 分表 | 合成输入与预期 |
| --- | --- |
| X | “招聘职位＝设备工程师”映射为岗位名称。“地区＝华东”可保留地区，工作城市列为缺项。无招聘人数时人数保持未知。 |
| B | “公司名称＝甲公司、上市公司名称＝乙公司、岗位＝采购员”。核实甲公司是招聘主体后映射企业名称。证券代码、精确或模糊匹配名称仅描述企业关联，均排除在可靠发布标识之外。 |
| C | “下属人数＝8、岗位＝主管”。从授权交付说明确认招聘主体，保留招聘人数未知。工作地点确认为城市时才映射工作城市。 |
| E | “企业名称＝丙公司、职位名称＝测试员、职位月薪＝面议”。分别映射企业名称、岗位名称与薪资。行业分类缺失时记录该缺项并允许提交。 |

分表内缺少原始链接和单次发布编号时，逐行出处充分的记录可导入并提示跨文件重复识别受限。可核验的出处示例为授权交付版本、分表和原始行定位。公开产品页只作字段目录参考。

## 风险、假设与待确认项

| ID | 状态 | 事项及影响 | 依据 |
| --- | --- | --- | --- |
| DB-A01 | 假设 | 合成验收使用预置账号、授权、来源用途及相互独立的范围。范围 ID 在两库对齐，标识和文件幂等按范围约束。 | `plan.md` B1/B2 |
| DB-A02 | 假设 | 合成验收以范围锁内的最终用户校验为写入准入时点。已完成的用户撤权阻止写入，准入后的撤权影响后续请求。本地来源用途变更按范围锁排序。 | `plan.md` B2、事务与并发 |
| DB-A03 | 假设 | 合成来源编号与链接去除首尾空白后精确比较。文件幂等依赖原始字节 SHA-256 的抗碰撞性。发布标识另比对完整规范值。 | `plan.md` B3、事务与并发，归纳 |
| DB-A04 | 假设 | 合成环境采用有界同步预览，以相关数据变化判定过期。 | `plan.md` B4 |
| DB-O01 | 待确认 | 真实来源的用途、个人信息裁剪、可保存的身份材料、证据和核验口径、首批实际文件及标识规范。用途不足时限制持久化和展示，实际样本通过后启用。 | 规格 R-01/R-02、O-01/O-02，技术方案 B1/B3 |
| DB-O02 | 待确认 | 生产身份接入、范围同步、撤权与已准入事务口径，以及重叠授权范围中的发布归属、字段可见性和更新权。范围 ID 漂移须阻断写入，重叠范围须先裁决再调整唯一性范围。 | 规格 INV-01/03、AC-25、O-01/O-04，技术方案 B2 |
| DB-O03 | 待确认 | 保存期限、预览附加时限、批次与文件键的清理联动，及恢复责任、规模、性能、可用性与审计留存。影响生产归档决策和验收阈值。 | 规格 O-05，技术方案 B4 |

数据库基线、旧空新有核验、双标识整批退回和列表排序均已随评审同步至技术方案。[技术方案](./plan.md)

## 追溯关系矩阵

### 实体、关系与表

| 设计 ID | 需求 | 相关 AC | 风险、假设或待确认项 |
| --- | --- | --- | --- |
| ENTITY-01、ENTITY-02、ENTITY-03、REL-01、TABLE-01 至 TABLE-05 | REQ-01 | AC-25 | DB-A01/02、DB-O02 |
| ENTITY-04、REL-02、TABLE-06 至 TABLE-08 | REQ-01、REQ-02 | AC-02、AC-24、AC-25 | DB-A01/02、DB-O01/02 |
| ENTITY-05、ENTITY-06、REL-03、TABLE-09 | REQ-02 | AC-02、AC-19、AC-20、AC-21、AC-23 | DB-A01/04、DB-O01/02 |
| ENTITY-09、REL-04、TABLE-10、TABLE-11 | REQ-02 | AC-02、AC-18、AC-19、AC-22、AC-23、AC-24、AC-26 | DB-A04、DB-O01/03 |
| ENTITY-07、REL-05、TABLE-12、TABLE-14 | REQ-02 | AC-02、AC-21、AC-24、AC-25 | DB-A01、DB-O01/02/03 |
| ENTITY-08、REL-06、TABLE-13 | REQ-02 | AC-19、AC-20、AC-23、AC-26 | DB-A01/03、DB-O01/02 |
| ENTITY-10、REL-07、TABLE-15 | REQ-02 | AC-21、AC-22、AC-23、AC-24、AC-25 | DB-A02/04、DB-O01/03 |
| ENTITY-11、REL-08、TABLE-16 | REQ-02 | AC-19、AC-23 | DB-A01/03、DB-O03 |
| ENTITY-12、REL-09、TABLE-17 | REQ-02 | AC-24、AC-25、AC-27、AC-28、AC-30 | DB-A01、DB-O01/03 |

### 字段、约束与索引

字段表的来源列给出每个 `FIELD-*` 的来源。以下映射给出相关完整性或查询依据，技术性字段及索引明确标为归纳。不存在查询依据的后续索引在索引设计中列为待确认。

| 字段或字段组 | 约束 | 索引 | 来源与作用 |
| --- | --- | --- | --- |
| FIELD-01-* 至 FIELD-05-* | CONSTRAINT-01/02/03/05 | INDEX-01/02/14/15 | REQ-01，归纳（当前身份、登录名、范围及撤销查找） |
| FIELD-06-* 至 FIELD-08-* | CONSTRAINT-01/02/03/06/10/12 | INDEX-01/03/16 | REQ-01/02，归纳（范围锁、渠道识别与用途） |
| FIELD-09-* | CONSTRAINT-01/02/03/04/09/10/12 | INDEX-01/04/05/06 | REQ-02，归纳（正式发布、稳定列表和疑似查询） |
| FIELD-10-*、FIELD-11-* | CONSTRAINT-01/02/03/04/05/06/07/08/10/11/12 | INDEX-01/07/08/09/17/18 | REQ-02，归纳（受控预览、批次结果和同批关联） |
| FIELD-12-* 至 FIELD-14-* | CONSTRAINT-01/02/03/04/05/07/08/09/12 | INDEX-01/10/11/12/19/20/21 | REQ-02，归纳（来源引用、身份唯一和字段出处） |
| FIELD-15-* | CONSTRAINT-01/03/05/09/10/11/12 | INDEX-01/22 | REQ-02，归纳（字段核验与旧值追溯） |
| FIELD-16-* | CONSTRAINT-01/02/03/10/11 | INDEX-01/08/13/23 | REQ-02，归纳（同授权范围内成功文件及原结果引用） |
| FIELD-17-* | CONSTRAINT-01/03/06/12/13/14 | INDEX-01/07 | REQ-01/02，按批次列位置保存映射及受控示例 |
| FIELD-09-18、FIELD-09-19、FIELD-11-15 | CONSTRAINT-09/12/15 | INDEX-01 | REQ-02，分析字段、出处与当批缺项 |
| FIELD-10-10、FIELD-10-11 | CONSTRAINT-11/12/14 | INDEX-09 | REQ-02，最近任务及历史兼容 |

### 验收验证矩阵

使用真实 MySQL 8.4 InnoDB、预置范围与来源用途，并从相同初始状态分别执行合成 Excel 和 CSV 样本。并发验证用两个独立数据库连接和明确同步点。以下为实现验收条件。[规格验收标准](./spec.md#验收标准-acceptance-criteria) · [技术方案验证契约](./plan.md#5-测试驱动与验收契约)

| 验收 | 数据库验证及通过标准 |
| --- | --- |
| AC-02 | 两种文件格式的行决策、正式字段、批次结果及来源投影一致。空人数和空发布日期留为 `NULL`，另验证超出 JavaScript 安全整数范围的正整数全程精确。 |
| AC-18 | 100 行文件的三处无效输入可查到行号、字段及原因，保存退回结果。对比整批前后的正式发布、证据、标识、字段出处和成功键均一致。 |
| AC-19 | 同范围同文件顺序重提、并行提交和响应丢失后重试均返回原成功批次，成功键与正式写入各生效一次。独立范围提交相同文件时只查找本范围的成功键。另一个文件的同发布同内容行跳过业务更新。 |
| AC-20 | 有出处无可靠标识的发布可新增并提示缺少标识。同名且可靠标识不同的发布独立，疑似提示不产生身份关联。发布更新后列表的首次生效排序键保持不变。 |
| AC-21 | 旧空新有和已有值变更均形成差异，获准核验后只生效已确认的有值字段及其新出处。输入留空的字段保留旧值和旧出处，查询可见获准核验依据。 |
| AC-22 | 含新增和未核验差异的批次提交时退回，能定位待核验字段，正式表和成功键保持原样。旧客户端修订号单独触发修订冲突。 |
| AC-23 | 预览后另一个连接改变发布版本、把未命中的标识关联到正式记录，或改变相关的同名候选集合。旧预览退回，先前成功写入保持有效。 |
| AC-24 | 合成联系信息在映射示例、重传处理、正式表、预览字段、差异、核验、问题及结果投影中均不可见，也未进入持久留存。获准片段、来源和出处仍可查。 |
| AC-25 | 对无结果行批次验证创建人授权和其他账号隔离。错误角色、撤权、跨范围 ID、越权来源和授权依赖故障均无法完成越权查询或写入。可见性过滤先于计数及分页，失败路径未披露受限内容。 |
| AC-26 | 同批同发布人数冲突时定位相关行和字段并整批退回。再验证一行双标识分别命中不同正式发布，以及经过其他行关联到不同正式发布的两类冲突。两种情况均整批退回，既有发布及其标识关系保持原样。 |
| AC-27 | 以相同初态分别运行标准／异名表头的 XLSX 和 UTF-8 CSV 四组输入。同名预填、异名人工映射经保存后，各组校验、拟提交变更和正式结果一致。重名列按位置区分，获准示例对应正确目标。覆盖多个空目标可保存、重复非空目标被拒（逐列返回冲突位置、原映射及预览状态不变）、修正后保存成功。 |
| AC-28 | 缺来源渠道映射返回目标字段和空行号，可补映射后重试。已映射但某行缺来源值返回行号与字段，整批退回。两种失败均无正式写入。 |
| AC-29 | 四项分析字段组合缺失时逐项回查当批缺项，新发布可提交。输入未知日期保持 NULL。验证隐藏字段不会因读取裁剪被误报为缺失。 |
| AC-30 | 双连接交错修改映射和提交旧修订。旧修订冲突，当前修订待预览时禁止提交。重传错误文件返回摘要冲突。重传正确后分别核对六项相同、仅出处变化的差异，前者保留核验，后者须重新填写依据。 |
| AC-31 | 从最近任务核对成功与退回批次的获准文件名、ID、处理时间、状态及逐行结果。成功发布立即可查。以迁移前旧批次验收文件名缺失、时间回退和结果可见性。 |
| INV-07 故障注入 | 在部分正式写入后诱发语句级写入失败及锁等待超时，从另一连接验证正式数据、来源、字段出处、批次生效状态及成功键均未残留。重试成功后只观察到一次生效。 |

### 课程体系与大纲（AC-41）

课程库 V003 在 course_system 记录授权范围、专业、学年、版本及同步修订。effective_course 保存目录属性，通过 system_id 归属体系；历史课程的 system_id 为空。体系内的课程编码与名称各自唯一，历史名称继续按范围唯一。直接建课时分配版本为零的课程标识，创建 suggestion_id 为空的 course_draft，教师认领与审批沿用 AC-36。大纲正文、技能点和课程单元保存在版本对应的 syllabus JSON。批准时按课程 ID 与基线版本原子发布，写入 course_audit。同步快照按教学用途裁剪后返回；技能点的显式标签关联使用标签摘要。
