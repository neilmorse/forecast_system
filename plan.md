# 人才智库系统技术实施方案

## 1. 审查结论与架构决策

| 项目 | 结论 |
| --- | --- |
| 实施范围 | 授权数据分析员上传招聘文件，确认本批映射，逐行校验、预览、核验并整批提交，再从最近任务查询批次结果与数据出处。 |
| 文档依据 | [需求规格](./spec.md)（含 2026-12-07 原型核验修订）、[项目宪法 v3.2](./.codex/rules/constitution.md)、[项目执行协议 v3.2](./AGENTS.md)、用户确认的 Java 8 和微服务架构图。保留领域模型用于业务分析与验收，开发采用常规 Spring 分层。当前为方案评审稿。 |
| 工程基线 | 五个后端服务统一使用 Java 8、Spring Boot 2.7.18 和 Maven。网关使用 Spring Cloud Gateway 3.1.9（Spring Cloud 2021.0.9），业务服务采用 Spring MVC 的 Controller、Service、MyBatis Mapper 分层，使用 Spring Security 和 MapStruct。四个业务库统一采用关系型 MySQL 8.4（InnoDB），Nginx 托管 Vue 3 SPA 并将 `/api` 转发至网关。兼容性及支持期限见第 6 节。 |
| 验收口径 | 同一组合成数据制作标准表头和异名表头的 XLSX、UTF-8 CSV 共四份。每次重置初始数据与授权，比较映射后的校验、拟提交变更和正式记录。JSON 接入及导入后的自动分析属后续里程碑。 |

### Spec 审查

- 已确认两种格式共用目标字段、本批映射确认、可逐行定位的入库错误与可继续提交的分析缺项。原有发布识别、字段核验、整批原子性和同范围成功文件幂等继续适用，来源授权覆盖取得、留存和展示。依据为 `REQ-01/02、INV-01/03/07、AC-02、AC-18–31`。
- 同批身份冲突、未核验更新、预览后相关记录变化、权限不足和隐私越界都有明确处理入口。映射示例、预览、正式数据和结果页统一使用后端授权裁剪后的字段。前端负责状态与反馈，后端负责规则、授权和一致性。来源为 `spec REQ-01/02、AC-18、AC-22–26`。
- 当前开发验收依赖合成文件和预置账号及授权，数据来源和人工核验通过文件与出处完成。真实渠道、学校身份体系和任何外部 HTTP 集成尚待确认。来源为 `spec 外部依赖与约束、O-01/02/04`。

| 编号 | 缺口或歧义 | 当前处理与解除条件 |
| --- | --- | --- |
| B1 | **真实数据启用阻塞。** 来源、留存与展示规则、可保存的身份材料、字段脱敏和核验依据口径待确认。 | [需项目定制] 合成环境使用预置来源用途及固定样本验证。真实启用前由学校确认来源授权、字段白名单、脱敏和证据规则，并用实际样本验收。来源为 `spec O-01/02、R-01、INV-01`。 |
| B2 | **重叠授权范围及生产身份接入待决。** 规格要求同次发布去重，也要求受限数据不可披露。相同原始链接横跨授权范围时，发布身份的全局归属、字段可见性和更新权尚无裁决。 | 假设：合成验收使用独立授权范围及预置账号。上线前由学校确认身份接入、数据授权来源和跨范围归属。跨服务撤权与已获准的在途提交的先后口径见第 2 节，须在生产身份接入评审时确认。来源为 `spec INV-01/03、AC-25、O-01/04`。 |
| B3 | **真实文件样本和标识格式待确认。** 首批实际文件样本缺失。 | 假设：合成模板使用带时区偏移的 ISO 8601 取得时间和 ISO 日期，原始发布日期也接受 Excel 日期单元格。2026-11-24 数据库设计评审已确认：旧空新有须逐字段核验，双标识命中不同已有发布须整批退回并提示核对源文件。已有发布间的合并另行评审。来源为 `spec REQ-02、O-02、R-02` 与本次评审。 |
| B4 | **生产非功能验收阻塞。** 文件规模、吞吐、可用性、批次和核验依据留存期、登录与操作审计口径待量化。 | 假设：合成环境采用有界同步预览，相关数据变化或本批映射修改使旧预览失效。[需项目定制] 上线前确认容量和生命周期参数，包括预览是否有额外时间上限、批次清理与文件幂等记录如何衔接，补充验收阈值。来源为 `spec 非功能需求、INV-07、O-05`。 |
| B5 | **Java 8 依赖维护风险。** Spring Boot 2.7 和 Spring Cloud 2021.0 的开源维护已结束，声明兼容 Java 8 只证明运行基线。 | 合成环境用所列开源版本建立可复现基线。[需项目定制] 生产部署前确认 JDK 发行版、Spring 支持及补丁来源，并在 Java 8 上验证实际投产依赖。来源为用户指定 Java 8、`constitution §3/5`。 [Spring Boot 2.7.18 发布说明](https://spring.io/blog/2023/11/23/spring-boot-2-7-18-available-now/) · [Spring Cloud 2021.0.9 发布说明](https://spring.io/blog/2023/12/20/spring-cloud-2021-0-9-aka-jubilee-is-now-available/) |

### 合宪性与核心决策

- 按 `spec → plan → tasks → code → verify` 推进。业务术语沿用规格，验收场景先形成失败测试。发现业务行为、关键约束或技术方案需变更时按宪法和 AGENTS 的熔断机制先完成文档裁决。来源为 `constitution §1–8、AGENTS §1–5`。

| 决策 | 候选与取舍 | 依据 |
| --- | --- | --- |
| 五个部署单元、四个业务库 | 按图划分网关、用户、AI、数据和课程服务，使用独立数据库归属隔离变更。服务拆分增加部署和调用故障面，人工导入的正式写入全部集中到 `data-service/data_db`，使批次一致性由本地事务保证。 | 用户提供的架构图、`spec INV-07`、`constitution §4` |
| 保留受控的结构化预览 | 同步解析后持久化必要的行决策、差异和校验结果，支持跨请求核验和查询。只存内存无法稳定恢复预览；存原文件会扩大敏感数据留存面。 | `spec REQ-02、INV-01、AC-24`、假设 B4 |
| 授权范围内串行提交 | MySQL InnoDB 事务与已存在的授权范围控制行锁配合，以数据库唯一约束保护可靠身份和成功文件。逐发布锁有更高并发，但要单独处理预览时不存在的发布标识、锁顺序及重试。 | `spec INV-03/07、AC-19/23/26`、假设 B2/B4 |
| 网关 JWT 与业务授权 | `user-service` 签发 JWT，`gateway-service` 校验令牌，`data-service` 核对当前角色、授权范围和来源用途。逐请求重检权限会增加内部调用，但可避免有效 JWT 继续使用已撤销的授权。 | 用户提供的架构图、`spec REQ-01、INV-01、AC-25`、假设 B2 |
| 两种格式共用导入规则 | Excel 和 CSV 均按本批已保存的源列映射解析为统一的导入行，由同一业务服务处理模板字段、来源权限、去重和校验。共用规则有助于保证两种格式的验收结果一致。 | `spec REQ-02、AC-02`、`constitution §3/4` |

### 工程根目录与文件归属

项目根目录为包含 `spec.md`、`plan.md` 和 `AGENTS.md` 的目录，当前为 `/home/neil/Projects/forcast_system`。`tasks.md` 位于该根目录。任务所列文件均使用从根目录起算、包含文件名的相对路径。目录随首个实际文件创建。

| 归属 | 路径与约定 |
| --- | --- |
| 后端构建 | `backend/pom.xml` 聚合当前三个服务，Maven Wrapper 入口为 `backend/mvnw`，配置归入 `backend/.mvn/wrapper/`。 |
| 网关服务 | `backend/gateway-service/`，基础包 `com.yt.gateway`。负责公开路由、JWT 校验、限流、请求标识及网关错误映射。 |
| 用户服务 | `backend/user-service/`，基础包 `com.yt.user`。负责会话、令牌撤销、内部授权检查及 `user_db`。 |
| 数据服务 | `backend/data-service/`，基础包 `com.yt.data`。负责文件解析、导入规则、批次、招聘发布、来源证据及 `data_db`。可独立测试的规则使用普通 Java 类，沿用 Spring 分层。 |
| 源码、测试与 SQL | Java 包统一使用 `com.yt` 前缀。各模块使用 Maven 的 `src/main/java/`、`src/test/java/` 和 `src/main/resources/`，测试包与被测代码包对应。迁移脚本分别归入 `backend/user-service/src/main/resources/db/migration/` 和 `backend/data-service/src/main/resources/db/migration/`。 |
| 前端 | Vue 工程位于 `frontend/`。传输类型、HTTP Client、DTO 到页面模型的转换分别归入 `frontend/src/api/types/`、`frontend/src/api/`、`frontend/src/services/`。Store、Composable、路由、页面和组件分别归入 `frontend/src/stores/`、`frontend/src/composables/`、`frontend/src/router/`、`frontend/src/pages/` 和 `frontend/src/components/`。 |
| 契约样例、Mock 与业务样本 | MVC 与前端 Service 测试共读 `tests/fixtures/contracts/` 内的 JSON。合成招聘数据及对应的 Excel、UTF-8 CSV 归入 `tests/fixtures/imports/`。前端 HTTP Mock 归入 `frontend/tests/mocks/`，Vitest 测试与被测文件同目录，以 `.test.ts` 结尾。 |
| 浏览器验证与同源入口 | Playwright 配置为 `frontend/playwright.config.ts`，用例归入 `frontend/tests/e2e/`。开发代理配置为 `frontend/vite.config.ts`，部署入口配置为 `deploy/nginx/nginx.conf`。两种入口均将 `/api` 转发到网关。 |

人工导入建设网关、用户和数据三个服务。AI 与课程服务分别随对应业务里程碑接入。

### 架构追踪编号

任务按下表引用架构决策。测试任务同时引用其验证的规格验收编号。

| 编号 | 可追踪的决策或约束 | 本计划依据 |
| --- | --- | --- |
| `ARCH-01` | 服务与数据库归属、当前三服务边界、业务服务内分层 | §1「五个部署单元、四个业务库」、§2「部署拓扑与服务边界」「业务服务内模块与依赖」 |
| `ARCH-02` | 受控结构化预览、示例值与字段留存、展示裁剪、上传暂存与清理 | §1「保留受控的结构化预览」、§4「数据保护」 |
| `ARCH-03` | 授权范围锁、映射、预览与核验的修订号、本地事务、成功文件幂等与故障回滚 | §1「授权范围内串行提交」、§2「事务与并发」 |
| `ARCH-04` | JWT 签发、校验与撤销、内部服务身份及操作时授权复核 | §1「网关 JWT 与业务授权」、§3「REST 路由」、§4「身份与服务信任」 |
| `ARCH-05` | 两种格式及两种表头经批次映射解析为统一导入行，区分必要映射、行错误与分析缺项，共用校验、发布识别和差异判定规则 | §1「两种格式共用导入规则」、§2「状态流转与不变量」 |
| `ARCH-06` | REST 路由、映射与重传预览契约、DTO、分页、精确人数、稳定错误码及前后端契约样例 | §3「REST 路由」「核心 DTO 与错误语义」「前后端联动验证约束」 |
| `ARCH-07` | Vue 页面、内存会话、分步导入、最近任务与文件内存引用、错误交互与同源 API 接入 | §3「页面与状态」「前后端联动验证约束」 |
| `ARCH-08` | Nacos 注册发现与配置、Redis 限流、关键依赖故障的显式反馈 | §4「配置与环境」「网关限流」、§6「版本适配与验证门槛」 |
| `ARCH-09` | 请求标识跨服务传播、日志字段限制、就绪与存活检查 | §3「核心 DTO 与错误语义」、§4「可观测性」 |
| `ARCH-10` | Java 8 与前端构建基线、分层验证工具、真实 MySQL 并发验证及浏览器验收出口 | §5「分层测试策略」「当前验收逐项映射」、§6「端到端里程碑」「版本适配与验证门槛」 |

## 2. 领域模型与服务结构

### 部署拓扑与服务边界

```mermaid
flowchart TD
    SPA["Vue SPA · Nginx"] --> G["gateway-service"]
    G --> U["user-service"]
    G --> A["ai-service"]
    G --> D["data-service"]
    G --> C["curriculum-service"]
    U --> UD[("user_db")]
    A --> AD[("ai_db")]
    D --> DD[("data_db")]
    C --> CD[("curriculum_db")]
    D -->|"人工导入 · 核对身份权限"| U
    D -.->|"后续 · AI 能力接口"| A
    D -.->|"后续 · 课程接口"| C
```

| 部署单元 | 数据归属 | 人工导入里程碑与后续边界 |
| --- | --- | --- |
| `gateway-service` | 无业务库 | 网关按白名单转发，校验 JWT、限流、传播链路标识并归一错误。公开 API 均经网关。 |
| `user-service` | `user_db` | 维护账号、角色、访问授权和登录令牌状态。当前用预置账号及授权支持登录、登出和即时权限核对；完整管理与审计按规格后续验收。 |
| `data-service` | `data_db` | 数据采集、治理和主题库。当前负责人工导入、来源用途、发布与批次查询；分析、预测、报告为架构归属，具体交付按规格里程碑确认。 |
| `ai-service` | `ai_db` | 模型接入与 AI 能力封装。后续承接获准的抽取等用例，人工导入验收不依赖该服务。 |
| `curriculum-service` | `curriculum_db` | 课程、技能点及项目相关能力的归属。课程与审批按需求规格排期，项目能力以获批需求为准。 |

- 四库分别使用所属服务的账号和迁移脚本。跨服务读取通过受保护的内部 API，发布、来源证据、批次与核验数据由 `data-service` 独立持有。人工导入只依赖网关、用户、数据三个部署单元及其所需基础设施。其余部署单元在对应里程碑接入，最终形成图示五服务四库。
- Nacos 负责内部注册发现和非敏感环境配置，固定需要暴露的网关路由。Redis 服务于网关限流。RocketMQ、XXL-Job、对象存储纳入目标架构，分别随明确的异步、调度和授权文件留存需求启用。当前导入在请求内解析，正式留存限于 `data_db` 内获准的结构化信息和脱敏片段。

### 人工导入领域模型

领域模型沿用 `spec` 的术语，描述业务对象、身份、关系和规则，供接口、数据设计及测试共用。图中关系为业务语义，数据库结构和 Java 对象按实施需要映射。来源为 `spec 术语表、REQ-02、INV-01/03/07`。

| 类型 | 概念 | 业务含义与关系 |
| --- | --- | --- |
| 核心实体 | 招聘发布 | 一次招聘对外发布。同一企业可就同一岗位多次发布，同次发布也可由多个来源取得。正式发布有内部标识及记录版本，影响发布内容或身份判断的变更会更新版本。 |
| 核心实体 | 导入批次 | 一份上传文件的整批处理记录，以批次 ID 跟踪字段映射、版本、预览、核验、提交及结果。批次归属于一个授权数据范围，原始文件只在受限解析期间处理。 |
| 批次配置 | 字段映射 | 用源列位置标识文件内的列，保存与目标字段的对应关系。标准表头按同名预填，异名列可人工修正，如“招聘职位”对应“岗位名称”、“月薪范围”对应“薪资”。同名建议也须经分析员保存确认。未匹配的列可留空，必要目标的缺项在校验时报告。 |
| 业务实体 | 企业、岗位 | 企业对应的职位可出现多次招聘发布。企业名与岗位名用于定位疑似重复；企业资料合并和岗位管理依需求另行设计。 |
| 业务实体 | 数据来源 | 学校取得招聘数据的渠道。来源决定相应内容可取得、可留存和可展示的范围。 |
| 值对象 | 招聘需求 | 一次招聘发布表达的人数和能力要求。人数为正整数或未知，技能要求等字段按授权范围处理。 |
| 值对象 | 来源证据 | 记录来源渠道、取得时间、原始链接、出处和可选的发布编号。可靠身份线索取来源渠道加发布编号，或原始发布链接；有出处且缺少两类标识时仍可导入并提示重复判断限制。 |
| 批次明细 | 导入行、字段差异 | 导入行记录文件行号、预览决策和问题；匹配已有发布时可产生多项非空字段差异。模板校验失败的批次可能没有可处理的明细。 |
| 值对象 | 核验依据 | 分析员核对来源后为某项拟更新字段填写的依据，绑定批次版本、行及字段差异，记录核验人和核验时间。 |

```mermaid
flowchart LR
    Company["企业"] -->|"招聘一个或多个岗位"| Job["岗位"]
    Job -->|"可多次发布"| Publication["招聘发布"]
    Publication -->|"表达"| Demand["招聘需求"]
    Publication -->|"可关联多份"| Evidence["来源证据"]
    Evidence -->|"来自一个渠道"| Source["数据来源"]
    Batch["导入批次"] -->|"含零至多条有效解析明细"| Row["导入行"]
    Batch -->|"保存本批配置"| Mapping["字段映射"]
    Mapping -->|"按位置识别"| Column["源列"]
    Mapping -->|"确认列含义"| Target["目标字段"]
    Row -->|"最多关联一条已确认发布"| Publication
    Row -->|"可提供来源"| Evidence
    Row -->|"可出现多项"| Change["字段差异"]
    Change -->|"核验后记录"| Basis["核验依据"]
```

- **三种身份各有用途。** 同次发布用可靠标识匹配；同成功文件用授权范围和文件摘要识别；字段核验用预览版本、行号和字段绑定。发布重复判断、文件幂等与核验有效性分别对应 `AC-19/20`、`AC-19`、`AC-21/22/23`。
- **一致性按整批控制。** 一个批次可涉及多条发布，只有整批提交成功时正式变更与来源引用才一并生效。行校验、发布识别、差异判定与提交编排由 Service 承担，按本节的状态与事务规则执行。来源为 `spec INV-07、AC-18/22/23/26`。

### 状态流转与不变量

```mermaid
stateDiagram-v2
    state "待确认映射 MAPPING_REQUIRED" as MappingRequired
    state "待校验 PENDING_VALIDATION" as PendingValidation
    state "待核验 REVIEW_REQUIRED" as ReviewRequired
    state "可提交 READY" as Ready
    state "整批退回 REJECTED" as Rejected
    state "已生效 COMMITTED" as Committed
    [*] --> MappingRequired: 新文件上传成功
    MappingRequired --> PendingValidation: 保存映射
    PendingValidation --> PendingValidation: 修正映射或补齐必要映射
    ReviewRequired --> PendingValidation: 修改映射使预览失效
    Ready --> PendingValidation: 修改映射使预览失效
    PendingValidation --> Rejected: 校验发现无效行或同批冲突
    PendingValidation --> ReviewRequired: 校验通过且有更新待核验
    PendingValidation --> Ready: 校验通过且无需核验
    ReviewRequired --> ReviewRequired: 保存部分核验
    ReviewRequired --> Ready: 完成全部字段核验
    Ready --> ReviewRequired: 修改或撤回部分核验
    ReviewRequired --> Rejected: 提交时仍有待核验项
    Ready --> Rejected: 提交时相关发布或身份匹配已变化
    ReviewRequired --> Rejected: 提交时预览已过期
    Ready --> Committed: 授权与事务内复核通过
    Committed --> Committed: 同授权范围同文件返回原结果
    Rejected --> [*]: 更正或重新上传生成新批次
```

- 校验先检查映射覆盖企业名称、岗位名称、来源渠道、取得时间，以及原始链接或出处至少一项。缺必要映射时返回缺少的目标字段，批次停在待校验，可修正后重试。映射齐备后逐行检查必填值和人数（正整数或空）；缺值或非法值定位到行号、字段和原因，批次退回。两类问题均阻止提交。依据为 `REQ-02、AC-18、AC-28`。
- 工作城市、行业分类、技能要求、原始发布日期为分析字段。通过入库校验的记录逐项列出实际缺项，仍可提交，空日期和人数显示为未知。地区能明确到城市时才可映射为工作城市；岗位编码须有可核对的单次招聘发布标识依据才可映射为发布编号。依据为 `AC-02、AC-27、AC-29`。
- 匹配采用同一来源的发布编号或相同原始发布链接。两个标识均缺失但有出处时可导入并提示跨文件重复无法可靠判断。同企业同岗位且标识不同只提示疑似重复。同批同次发布且内容不同，列出相关行和字段并阻断。两个可靠标识指向不同已有发布时整批退回，保留既有归属。假设：合成数据中的编号、原始链接去除首尾空白后精确匹配，保留大小写及链接查询参数。来源为 `spec INV-03、AC-19/20/26、O-02` 与 B3 评审。
- 已识别发布以获准的非空业务字段比较。一致时跳过业务写入。非空差异逐字段显示旧值与拟更新值、出处和核验状态，旧值为空的补录也须核验。提交只写入已核验的差异，空白保留旧值。来源渠道、取得时间与出处作为来源证据独立记录。来源为 `spec REQ-02、AC-19/21/22` 与 B3 评审。
- 每条批次行记录保留获准的来源、取得时间及出处。相同内容的来源材料可从对应批次查询。若引入可留存的可靠标识，保存其与已确认发布的关系，并与该批次一起生效，用于后续识别及并发复核。来源为 `spec INV-01/03/07、REQ-02、AC-02/19`。
- 整批退回只落批次决策与可展示的错误，正式记录维持原样。业务退回后的纠正或重新预览使用新批次。数据库故障、越权及同批次旧页面版本提交分别按第 3 节处理。来源为 `spec INV-07、AC-18/22/23/25/26`。

### 业务服务内模块与依赖

| 层 | 职责 |
| --- | --- |
| Controller | 处理 MVC 请求校验、Bearer JWT 身份解析、JSON DTO 与状态码映射，调用 Service。网关单独使用 WebFlux。 |
| Service | 编排上传、本批映射、校验预览、核验、提交与查询，负责事务、授权检查和业务结果。发布匹配、差异比较和行校验使用可独立测试的普通 Java 类，输入为导入行和查询结果。 |
| MyBatis Mapper | 提供导入批次、招聘发布及来源用途所需的查询、锁和持久化操作。SQL 和数据库映射由 Mapper 管理。 |
| 文件解析与内部 HTTP 客户端 | Excel、CSV 解析输出统一行模型。内部 HTTP 客户端封装对 `user-service` 的身份权限查询。 |
| 前端 | 页面经 Composable、Pinia 和 Service 协调流程。路由守卫管理导航体验，服务端逐次判权。页面模型由 API DTO 转换得到。 |

- Service 经 Spring DI 注入所需 Mapper、文件解析器和内部 HTTP 客户端。解析器按格式分派，导入规则共用。核验时间及将来获批的预览期限通过注入的 `Clock` 处理。
- Service 完成来源用途检查和字段裁剪后生成可写入的批次数据。开发验收使用合成授权验证允许留存和展示的来源字段及核验依据。

### 事务与并发

1. **上传、映射与预览。** 上传时检查身份和范围，有界解析文件、计算原始字节 SHA-256。按当前授权复用同范围成功文件的原结果，或创建待确认映射批次。写操作在 `data_db` 的 InnoDB `READ COMMITTED` 事务内先锁已有范围控制行并复核授权。操作已有批次时再锁该批次并校验修订号。[MySQL 8.4 事务隔离级别](https://dev.mysql.com/doc/refman/8.4/en/innodb-transaction-isolation-levels.html)
   - 保存映射只确认源列含义。实质变更时在同一事务递增修订号并撤销旧预览的可提交资格，进入待校验。旧修订号提交返回 `409 BATCH_REVISION_CONFLICT`，保留新映射及当前批次。
   - 预览请求重传文件并携带当前修订号。在事务外有界解析并核对摘要，在锁内重检映射、来源用途和授权。按已保存映射校验，记录可靠标识命中和未命中、相关发布版本及候选集合。在相同范围锁内重新查询未命中的标识。
   - 新预览生成后，逐项比较同一批次中发布身份、行号、字段、旧值、拟更新值和出处。写入非空旧值前复核其证据来源当前对该字段的留存许可；许可不足返回 `403` 并回滚本次预览。六项全部一致才把既有核验关联到新预览并保留原核验人、时间和依据，其余差异须重新核对出处和填写依据。生成预览与更新状态、修订号原子生效。依据为 `INV-01/07、AC-19/23/25/30`。
2. **核验。** 应用在 `data_db` 内先锁授权范围、后锁批次，校验当前访问授权、批次状态及客户端修订号，再保存引用预览差异的字段核验并递增修订号。来源为 `spec AC-21/22/25`。
3. **提交。** 沿用该加锁顺序，在锁内调用 `user-service` 实时复核账号、角色和范围，并在本库复核来源用途及可见性。授权通过后先查成功文件。其余请求复查修订号、行错误、核验完整性和预览快照。相关标识新增命中、身份关联、相关候选集合或记录版本变化均整批退回。来源为 `spec INV-01/07、AC-19/22/23/25`。
4. **一次生效。** 人工导入以提交成功为完成条件，后续分析状态独立记录。一个 `data_db` 事务保存正式记录、来源引用、已确认的字段变更与核验依据、成功幂等记录及批次结果。数据库保障授权范围内可靠发布标识及成功文件键唯一。假设：文件键由服务端授权范围 ID 与原始字节 SHA-256 组成，跨文件发布识别仍适用业务规则。来源为 `spec INV-03/07、AC-19/21`。
5. **失败与重试。** 可预期退回在正式写入前持久化受控结果。死锁、锁等待超时和其他意外写入错误均退出并回滚整笔本库事务，因为 InnoDB 的部分错误默认只回滚失败语句。响应丢失后，同批或同文件重试可核对原结果，网关对写请求禁止自动重放。改动发布、发布身份或来源用途的写入口遵循同一范围锁协议。来源为 `spec INV-01/07、AC-23/25、constitution §6`。 [MySQL 8.4 InnoDB 错误处理](https://dev.mysql.com/doc/refman/8.4/en/innodb-error-handling.html)

- 假设：用户授权以锁内向 `user-service` 的最终校验作为本次写入的准入时点。此前已完成的撤权必须阻止写入；之后发生的用户撤权影响后续请求，已准入事务可以完成。来源用途撤销与数据写入在 `data_db` 中按同一把范围锁排序。授权接口超时或不可用时返回 `503` 并回滚；B2 评审需确认在途提交的撤权口径。
- 人工导入的内部权限调用只读取 `user_db`。AI 和课程调用留待相应业务流程，发布、核验、幂等与批次结果的提交边界完整落在一个数据库中。

## 3. 前后端边界与 API 契约

### 页面与状态

登录为公共入口。下表的角色以规格授权为准，七个主页的展示进度与正式服务交付阶段分别核对。

| 业务主页 | 场景与需求 | 交付阶段及边界 |
| --- | --- | --- |
| 产业数据看板 | SCN-02 / REQ-04 | 当前展示 AC-32 导入和发布概况。后续按期间、区域、行业、岗位族筛选，分别展示去重发布条数和已知需求人数。趋势时间粒度、热度、紧缺度、预警阈值及 AI 协同岗位判定和占比口径见 O-02。 |
| 岗位与技能分析 | SCN-02 / REQ-04、SCN-03 / REQ-05 | 后续。关联授权岗位、城市、薪酬与可分析的技能标签。 |
| 专业调整建议 | SCN-05，涉及课程时关联 REQ-07 | 候选。采纳后的流转、责任人和交付阶段见 O-06。课程变更沿用 AC-08、AC-09 的审批边界。 |
| 课程与技能点 | SCN-04 / REQ-06、REQ-07 | 后续。课程覆盖证据、变更草稿、提交与审批。 |
| 数据导入与分析 | SCN-01 / REQ-02 | 当前交付人工导入与结果查询，自动分析在后续阶段交付。 |
| 报告与成果 | SCN-06，需求和验收项待定义 | 候选。报告发布责任、外部评审可见范围、下载权限及交付阶段见 O-07。 |
| 系统管理 | SCN-01 / REQ-01、REQ-03，SCN-03 / REQ-05 | 当前验证导入授权。完整用户管理、审计、来源与模型配置按后续规格及 O-01/03/05 推进。 |

| 路由 | 职责 |
| --- | --- |
| `/login` | 登录及会话过期反馈，保留可安全返回的站内页面地址。 |
| `/scopes/:scopeId/dashboard` | AC-32 正式首页。从 `frontend/src/workspace/` 加载正式工作区导航和样式，以当前会话分别读取批次及发布分页接口。正式业务沿用原路由和鉴权。 |
| `/scopes/:scopeId/imports` | 下载标准模板、新建导入、查看最近任务。按授权展示文件名、批次标识、处理时间和导入状态。已提交和退回批次均可进入逐行结果，成功记录可立即查询。 |
| `/scopes/:scopeId/imports/:batchId` | 查看源列、获准示例、目标字段、匹配方式和确认状态，保存映射后校验预览。可逐字段核验、提交、查看行错误和分析缺项。映射修改后在同批重新校验。 |
| `/scopes/:scopeId/recruitment-publications` | 分页查询授权内的导入招聘发布，查看发布详情和获准出处，空人数、空原始发布日期显示为“未知”。 |

- 会话 Store 在内存管理 JWT、登录态和范围选择，API Client 统一发送 `Authorization: Bearer`。假设：合成验收的令牌到期或整页刷新后重新登录，随后可回到原批次查询。导入 Store 管理批次 ID、修订号和请求状态。页面统一展示加载、空态、权限不足、逐行反馈及可重试故障。浏览器持久存储不保存 JWT、文件、预览或核验依据。
- 路由 `scopeId` 和资源 ID 用于定位，页面上的角色和范围辅助导航。网关校验 JWT，数据服务检查当前角色、数据范围及来源授权。列表先按授权过滤再分页计数；批次、错误及预览使用相同的字段展示限制。无权核验必需差异时拒绝核验或提交。来源为 `spec AC-24/25`。
- 混合来源批次按可见行开放（T034–T037 决策 A）。当前来源展示许可覆盖至少一项已留存的内容或一项受控行问题时，该行可见。文件确实未填来源的行可按范围查看受控诊断。预览记录这一事实，标记不保存原文或受限来源标识。已识别但未留存来源标识的行及缺少可信标记的旧记录均无法通过无来源诊断取得可见性。对已生成结果的批次，至少有一条可见行或有可披露的文件级诊断时，批次可见。结果回执、计数及分页总数遵循同一投影。来源为 `spec INV-01、AC-18/24/25`。
- 待映射、待校验批次尚无可见行时，允许创建人凭当前有效的操作及范围授权打开本批工作页。此时仅展示获准的批次元数据、列标识和映射。开始产生结果后，最近任务、文件名、示例、行明细、缺项与计数均按当前授权投影。受限字段不会因其被裁剪而显示为业务缺项。
- 浏览器在本次导入页面流程内暂持所选 `File`。生成或刷新预览时重传，页面刷新后可重新选择同一文件。退出流程、切换范围或登出时释放文件引用。

### REST 路由

公开路径由 Nginx 转发至 `gateway-service`，保留 `/api` 前缀。会话路由转发给 `user-service`，导入和招聘发布路由转发给 `data-service`。除登录外，公开 API 都需要 Bearer JWT；所有路由适用 `429` 限流及 `500/503` 系统失败，受保护路由还适用 `401/403`。

数据接口使用 `/api/scopes/{scopeId}` 作为共同前缀。分页请求使用 `page`（从 1 起）、`size`（正整数，服务端上限）。批次行按行号升序，批次列表按创建时间和批次 ID 倒序，发布列表按首次生效时间和发布 ID 倒序。

| 接口路径 (URL) | Method | 功能描述 | 核心 Request | 核心 Response | 异常状态码 |
| --- | --- | --- | --- | --- | --- |
| `/api/session` | POST | 登录并签发 JWT | `LoginRequest` | `200 LoginResponse` | 400、401、429、500、503 |
| `/api/session` | GET | 查询已认证用户及当前授权范围 | Bearer JWT | `200 SessionView` | 401、429、500、503 |
| `/api/session` | DELETE | 撤销当前 JWT | Bearer JWT | `204` | 401、429、500、503 |
| `/api/scopes/{scopeId}/import-template` | GET | 下载统一目标字段模板 | `format=xlsx 或 csv`，默认 xlsx | `200` 模板文件（CSV 为 UTF-8） | 400 |
| `/api/scopes/{scopeId}/import-batches` | POST | 上传文件并建立待确认映射批次 | multipart 的 `file` | `201 ImportBatchView`，已成功的同范围文件返回 `200` 原结果 | 400、413、415、422 |
| `/api/scopes/{scopeId}/import-batches/{batchId}/mapping` | GET | 查看列映射及获准示例 | 无 | `200 MappingView` | 404 |
| `/api/scopes/{scopeId}/import-batches/{batchId}/mapping` | PUT | 保存或修正本批映射 | `SaveMappingRequest` | `200 MappingView`，返回当前修订号 | 400、404、409、422（含 `DUPLICATE_TARGET_MAPPING`） |
| `/api/scopes/{scopeId}/import-batches/{batchId}/preview` | POST | 按已保存映射重新解析并校验 | multipart 的 `file, revision` | `200 ImportBatchView`，行明细通过 rows 查询 | 400、404、409、413、415、422 |
| `/api/scopes/{scopeId}/import-batches` | GET | 查询授权批次列表 | `page, size` | `200 Page<ImportBatchView>` | 400 |
| `/api/scopes/{scopeId}/import-batches/{batchId}` | GET | 查询预览头信息或最终批次结果 | 无 | `200 ImportBatchView` | 404 |
| `/api/scopes/{scopeId}/import-batches/{batchId}/rows` | GET | 分页查询行决策、差异、错误及核验依据 | `page, size` | `200 Page<ImportRowView>` | 400、404 |
| `/api/scopes/{scopeId}/import-batches/{batchId}/confirmations` | PUT | 替换本批当前字段核验集合，可先保存部分 | `ConfirmationsRequest` | `200 ImportBatchView`，含最新修订号 | 400、404、409、422 |
| `/api/scopes/{scopeId}/import-batches/{batchId}/submit` | POST | 明确提交整批并返回结果，同一已成功文件返回原结果 | `SubmitImportRequest` | `200 ImportBatchView` | 400、404、409、422 |
| `/api/scopes/{scopeId}/recruitment-publications` | GET | 分页查询授权内已生效的招聘发布 | `page, size` | `200 Page<PublicationView>` | 400 |
| `/api/scopes/{scopeId}/recruitment-publications/{publicationId}` | GET | 核对已生效的发布与来源证据 | 无 | `200 PublicationView` | 404 |

- **契约切换。** 现有 `POST /import-batches` 会在上传时生成预览。目标契约对标准和异名表头统一分步，实施时前后端、授权动作、Mock 与共享契约样例同步切换，历史批次详情和逐行结果继续可读。切换时仍待提交且缺少已确认映射的历史预览，提示重选原文件并从映射步骤重新开始。
- 内部权限接口为 `POST /internal/authorizations/check`。数据服务经双向 TLS 携带当前 Bearer JWT 和 `{scopeId, action}` 调用用户服务。模板下载、上传、读取或保存映射、校验预览、核验、提交和查询均按操作核权。允许返回 `204`，身份或权限不足返回 `401/403`。网关不公开内部路径。

### 核心 DTO 与错误语义

| DTO | 核心字段 |
| --- | --- |
| `LoginRequest / LoginResponse / SessionView` | `{username, password}` / `{accessToken, tokenType, expiresAt, session: SessionView}` / `{userId, roles[], scopes:[{id, label}]}`。`tokenType` 固定为 `Bearer`，响应禁止缓存。 |
| `MappingView / ColumnMapping` | `{batchId, revision, columns: ColumnMapping[]}`。每列含 `sourceIndex, sourceName, targetField, matchMethod, confirmed, sampleValues[]`。源列位置从 1 起，未映射的目标为 null，匹配方式为同名、人工或未匹配。示例仅返回当前可展示值，无法判定权限时返回空数组。 |
| `SaveMappingRequest` | `{revision, columns:[{sourceIndex, targetField, identityBasis?}]}`，保存整批选择，服务端核对列位置及目标字段，记录人工修正与确认。重名源列按从 1 起的 `sourceIndex` 区分，多个空目标表示明确跳过。每个非空目标最多选一个源列。将岗位编码用作发布编号时校验其识别依据。 |
| `ImportBatchView` | `id, scopeId, status, revision, fileName, processedAt, createdAt, completedAt, counts{insert, update, skip, warningRows, errorRows}`。最近任务以批次 ID 定位结果，展示获准的文件基本名和最近处理时间。终态使用成功或退回时间，历史记录优先用已有完成时间，再取创建时间。历史文件名缺失时返回 null，页面显示“未记录”。退回批次生效的新增与更新数均为零。 |
| `ImportRowView` | `rowNumber, action, publicationId, fields, sources[], changes[], missingAnalysisFields[], warnings[], issues[]`。`fields` 使用 `PublicationFields` 的授权投影，支持核对新增行。无有效决策时 `action` 为 `null`，有效值为 `INSERT / UPDATE / SKIP`。`publicationId` 仅当已经关联且允许展示时返回，否则为 `null`。 |
| `FieldChange / Confirmation` | `field, previousValue, proposedValue, confirmation` /`basis, confirmedBy, confirmedAt`。差异值用与相应字段一致的传输类型；空值使用 `null`。 |
| `ConfirmationsRequest / SubmitImportRequest` | `{revision, confirmations:[{rowNumber, field, basis}]}` / `{revision}`。不接受客户端提供的拟写入值、核验人或时间。 |
| `PublicationView / PublicationFields / SourceView` | `{id, fields: PublicationFields, sources: SourceView[]}` / `companyName, jobTitle, publishedOn, headcount, workCity, industryCategory, region, education, experience, salary, descriptionExcerpt, skillRequirements, toolRequirements, engineeringCapabilities` / `sourceChannel, obtainedAt, sourcePublicationNumber, originalUrl, provenance`。文本字段为字符串，来源与字段都使用允许展示的投影。 |
| `Page<T> / ErrorResponse / Issue` | `{items, page, size, total}` / `{code, message, requestId, batchId?, issues[]}` / `{code, rowNumber?, sourceIndex?, field?, message}`。只在调用方有权查阅时提供对应批次 ID，批量行问题通过行明细分页核对。 |

- ID 和修订号用字符串传输。取得时间及其余时间戳用带偏移的 ISO 8601，原始发布日期用 `YYYY-MM-DD` 或 `null`。人数用正整数十进制字符串或 `null`，Java 端按整数运算，以保留 JavaScript 安全整数范围外的精度。合成模板从容易被 Excel 自动改写的发布编号、精确长整数和带偏移时间使用文本单元格。目标字段枚举独立于上传表头，标准模板使用目标字段的中文名，CSV 多行引号内容视为一个逻辑行，表头为第 1 行。已裁剪的可选输出字段允许为 `null`，不会用“未知”掩盖解析或服务器错误。
- `400` 表示请求结构不合法，`401` 表示登录凭据或 JWT 无效、过期或已撤销，`403` 表示当前角色、显式请求范围或来源权限不足。按 ID 访问时，范围内不可见资源与不存在资源统一为 `404`。`413` 表示超过处理上限，`415` 表示文件格式不受支持，`429` 表示触发网关限流。
- `422` 表示模板、行规则、同批内容冲突或更新核验不满足。创建了退回批次时附可查询的 `batchId`。真实数据变化导致预览过期返回 `409 PREVIEW_STALE` 并保存退回结果。客户端修订号落后返回 `409 BATCH_REVISION_CONFLICT`，刷新后可继续核对当前批次。系统异常映射为 `500`，依赖临时不可用映射为 `503`，响应提供关联 ID。
- 保存映射时先校验整组选择。重复的非空目标返回 `422 DUPLICATE_TARGET_MAPPING`，`ErrorResponse.issues[]` 为每个冲突源列提供一项，含 `sourceIndex` 和目标 `field`。原映射、批次修订号与既有预览资格保持原值。保留一列后重新保存，按正常修订流程处理。
- 预览缺必要映射返回 `422 MISSING_REQUIRED_MAPPING`，问题含目标字段，行号为空。缺行值返回带行号和字段的 `422`。处于待确认或待校验状态时没有可提交的预览，返回 `409 PREVIEW_REQUIRED`。重传文件摘要不符返回 `409 FILE_MISMATCH`，提示重选原文件。以上可修正的映射、修订号和选错文件问题均保留当前批次。
- `missingAnalysisFields[]` 按工作城市、行业分类、技能要求、原始发布日期的目标键逐项返回。仅报告实际缺少且允许当前用户查看的项，新记录的缺项不阻断提交。
- 行级问题使用稳定的 `INVALID_FIELD`、`MISSING_PROVENANCE`、`DUPLICATE_CONTENT_CONFLICT` 或 `UNCONFIRMED_UPDATE` 等问题码。警告包含 `POSSIBLE_DUPLICATE` 与 `MISSING_PUBLICATION_IDENTIFIERS`。前端按问题码区分可继续处理的提示和阻断错误。
- 网关生成并传播 `requestId`，用统一错误结构封装认证、路由、限流和超时错误，并保留下游符合契约的状态码、`batchId` 和行级问题。Controller 通过 MapStruct 映射 API DTO 和服务层输入、结果。前端 Service 将传输 DTO 转为页面模型并保留稳定错误码。

### 前后端联动验证约束

| 约束目标 | 约束内容 | 验证/落地方式建议 |
| --- | --- | --- |
| **环境与配置** | API Client 使用相对 `/api`，开发 Vite 代理和部署 Nginx 均指向网关。 | 启动或 CI 通过前端地址验证 JWT 登录、Authorization 头、路由转发及批次接口，并确认内部路径无法经公开入口访问。 |
| **类型契约** | TypeScript 类型与 Jackson DTO 的字段、枚举、空值、日期及精确人数语义一致。 | MVC 契约测试与前端 Service 测试共用代表性 JSON 样例，校验序列化形状与 TypeScript 类型检查；评审核对完整字段清单。 |
| **异常拦截** | API Client 归一化 HTTP、业务、网络和解析错误，Service 或 Store 处理分支。 | 测试 `401/403/409/422/429/503` 和断网，断言 UI 收到结构化失败状态与请求 ID。 |
| **错误反馈** | 4xx、5xx 和业务异常显示明确反馈，行问题关联行号、字段和原因。 | 组件测试覆盖无权、需重预览、行错误和系统失败，确保列表空态与请求失败可区分。 |
| **契约同步** | 后端路由、参数或 DTO 变更时，在同一变更中更新 Service、类型与契约样例。 | MVC 契约、前端类型检查、Service 测试和关键联调均通过后验收。 |

## 4. 非功能性设计

- **显式失败。** Service 对可预期冲突返回含原因的业务结果，Controller 统一映射状态及错误体。MyBatis、事务及文件 I/O 等非预期故障按异常传播并保留诊断上下文。符合产品契约的文件内容错误与解析器异常分开处理，客户端按可纠正、可刷新和稍后重试三个操作反馈。
- **数据保护。** 数据服务对正式记录、预览、批次错误及核验依据应用来源用途、字段白名单和脱敏。Nginx 和网关透传上传流并限制体积，避免请求体被缓存到持久磁盘或写入日志；Servlet 如需 Multipart 暂存，使用有配额的内存卷并及时清理。解压、行数和并发上传有界，Excel 公式和外部链接保持静态。来源为 `spec INV-01、AC-24/25、O-01/05`。
- **映射示例与重传。** 首次解析只保存获准的文件基本名、摘要、列位置及可留存的列元数据。来源和列用途未确定时隐藏示例值。上传或重传期间按当前来源逐行检查取得、留存、展示许可，脱敏后仅把同时可留存和展示的必要示例纳入映射视图。每次查询再按当前授权裁剪，映射改变时清除已失效的示例。浏览器释放原文件后，凭同一文件重传可恢复解析。原始单元格、文件正文及受限示例均不进入持久化暂存、对象存储或日志。
- **合成验收的批次元数据许可（T126–T127，AC-24/25/27）。** 对已通过本次操作和范围授权的请求，文件名去除 Unix 或 Windows 路径后按大小写精确比对。允许留存和展示的基本名为 `standard.csv`、`standard.xlsx`、`aliases.csv`、`aliases.xlsx`。允许的原始表头为标准模板的 19 项（企业名称、岗位名称、来源渠道、取得时间、原始链接、出处、发布编号、原始发布日期、地区、工作城市、行业分类、学历、经验、薪资、岗位描述、招聘人数、技能要求、工具要求、工程能力），以及合成异名与识别依据样例中的公司名称、招聘职位、授权来源、实际取得时间、逐行出处、发布日期、地点、所属行业、月薪范围、证券代码、上市公司名称、下属人数、岗位编码。其他基本名和原始表头以 null 留存和返回，列位置照常保留。表头许可只涉及名称；单元格示例仍逐行按来源及目标字段用途核定，无法判明时为空数组。
- **合成岗位编码识别依据（T130–T131，REQ-02、AC-24/27）。** 固定 UTF-8 样本 `tests/fixtures/imports/identity-basis.csv` 的原始文件字节 SHA-256 为 `3159d47b250de44dc41b26eed1777c0b95faed0c156d5fa0354f604920ece0f1`。从 1 起的第 7 列为“岗位编码”。该列映射为 `sourcePublicationNumber` 时，获准留存的字段说明为“合成授权交付表第 7 列的字段说明：每次招聘发布分配独立且不复用的编号”。保存时以批次的上传摘要、原列位置、表头、目标和逐字相同的说明核对；仅将这段固定说明存入该列的 `identity_basis`。识别依据不匹配返回 `422`，保持原映射、修订号、预览资格和处理时间。
- **合成来源用途验收（T020–T021）。** 沿用 T005 的独立范围和来源，额外预置两条来源用途。合成岗位证据来源允许取得，薪资仅获准留存，地区仅获准展示。合成禁止新取得来源可展示既有的获准技能要求。留存投影在取得许可通过后应用留存白名单，展示投影对已留存字段应用当前展示白名单。缺少范围内来源用途时拒绝访问。来源为 `spec INV-01、AC-24/25`。
- **合成岗位证据片段（T020–T021）。** 合成岗位描述按行输入，`技能：` 开头的行提供获准的技能描述，`联系：` 开头的独立行承载联系信息。以 `技能：统计分析` 和 `联系：analyst@example.test` 两行为例，获准留存和展示的 `descriptionExcerpt` 均为 `统计分析`。去掉技能行标签与首尾空白，多条技能描述按原顺序换行保留。没有非空技能行时省略片段。人工核验依据中出现同类独立联系行时整组返回 `422`，问题指出核验行和字段，保留原核验和修订号。既有依据含受限联系行时隐藏该项核验，重建预览须重新核验，提交前可更正依据。此约定适用于固定格式的合成样本，真实来源的字段与脱敏规则继续按 B1 确认。来源为 `spec INV-01、AC-24`。
- **身份与服务信任。** 登录与令牌在 HTTPS 上传输。`user-service` 保存签名私钥，签发短期 JWT，登出在 `user_db` 撤销令牌 ID。网关和接收受保护 API 的业务服务验证签名、签发者、受众和有效期。网关清除客户端自带的用户、角色与范围转发头。服务端口和内部授权接口限内网，内部授权调用通过双向 TLS 认证服务身份。日志只记录必要标识和结果，省去 JWT、凭据和文件内容。来源为架构图、`spec REQ-01、INV-01、AC-25`。
- **配置与环境。** 服务由 `application.yml` 和环境变量引导启动，Nacos 提供分环境的服务发现和非敏感配置。应用启动时校验所需配置及所属数据库，JWT 密钥、库密码和基础设施凭据由部署环境注入。业务服务内部调用使用带连接及响应超时的 `RestTemplate`。真实环境受 B1/B2/B4/B5 约束。来源为架构图、`spec 外部依赖、O-01/04/05`。
- **网关限流。** 登录按可信代理提供的连接来源、受保护接口按已验证用户使用 Redis 令牌桶限流。Gateway 3.1.9 默认 Redis 限流器在 Redis 异常时放行，方案使用其 `RateLimiter` 扩展保留依赖错误，触发限额返回 `429`，限流依赖故障返回 `503`。 [Gateway 3.1.9 限流实现](https://github.com/spring-cloud/spring-cloud-gateway/blob/v3.1.9/spring-cloud-gateway-server/src/main/java/org/springframework/cloud/gateway/filter/ratelimit/RedisRateLimiter.java) · [Gateway 限流扩展](https://docs.spring.io/spring-cloud/docs/2021.0.9/reference/htmlsingle/#the-requestratelimiter-gatewayfilter-factory)
- **可观测性。** 使用 SLF4J + Logback 记录服务名、请求 ID、批次 ID、结果码、行数和分段耗时。网关生成并回传统一请求 ID，数据服务传播到权限查询，便于定位跨服务链路。就绪检查验证关键依赖，存活检查验证进程；运维健康端点仅内网访问。登录与操作审计事件及期限待 O-05。来源为架构图、`spec 非功能需求、REQ-03、O-05、constitution §6`。

## 5. 测试驱动与验收契约

### 分层测试策略

| 层 | 工具与完成条件 |
| --- | --- |
| 业务规则 | JUnit Jupiter 参数化测试覆盖源列映射、入库与分析缺项、核验复用、发布识别、空白规则、字段差异、同批冲突和标识冲突。测试输入为规范化导入行与候选发布。 |
| Service | JUnit 5 + Mockito 4 模拟 Mapper 和内部 HTTP 客户端，验证授权重检、服务超时、版本绑定、业务结果与错误传播。事务原子性使用真实 MySQL 8.4 InnoDB 验证。 |
| 网关 | Spring Boot Test 与 WebTestClient 验证路由、有效及无效 JWT、限流、请求 ID、内部路径隔离和下游错误透传。使用独立 Redis 检查限流，模拟下游不可用验证 `503`。 |
| 用户、导入与持久化 | MockMvc 及分别初始化的 `user_db` 与 `data_db`。验证令牌签发、撤销、当前权限查询、上传格式、授权、文件错误、本库回滚与同文件重试；用两条数据服务连接及同步点验证并发。 |
| 前端与端到端 | Vitest、Vue Test Utils 验证 Service、Store 与页面状态。Playwright 从 Nginx 或等效同源代理经网关、用户和数据服务执行登录到批次与发布查询的链路。两种格式均用合成输入。 |

### 表格驱动设计示例

| 输入组合 | 预期决策 / 结果 | 追踪 |
| --- | --- | --- |
| 同源样本分别用标准、异名表头生成 XLSX、CSV | 同名预填或人工修正后保存映射，四次预览、拟提交变更和入库结果一致，示例值对应获准目标 | AC-02、AC-27 |
| 缺来源渠道映射 / 已映射但第 3 行为空 | 前者指出目标字段，后者指出第 3 行和字段，两者均不能提交 | AC-28 |
| 入库必填完整，部分或全部四项分析字段为空 | 可提交，结果仅列出实际缺项，空日期显示未知 | AC-29 |
| 合成文件的“华东”映射为 `workCity` | 工作城市保持未知。仅在当前权限允许时将 `workCity` 列入 `missingAnalysisFields`，其余入库规则通过即可提交。 | AC-27、AC-29 |
| 已核验更新后改映射，同批内含受影响和完全相同的差异 | 旧预览提交返回 409，新预览只沿用六项均一致的核验，正式记录尚未修改 | AC-30 |
| 最近任务含已提交和退回批次，自动分析尚未启动 | 两批元数据及逐行结果可查，成功批次发布可查询 | AC-31 |
| 100 行中分别缺企业、人数为 1.5、链接和出处均空 | 三处行级问题，均含行号、字段与原因，整批退回 | AC-18 |
| 同来源同编号，或相同原始链接，有值业务内容一致 | 同次发布，业务写入跳过 | AC-19 |
| 标识均空但有出处；企业岗位同名而标识不同 | 可新增；前者提示无法可靠判断跨文件重复，后者提示疑似重复且分别保留 | AC-20 |
| 招聘人数 3→5，学历本次为空；只确认人数差异 | 整批提交后人数为 5、学历保留，可查核验依据 | AC-21 |
| 新增行与一项未确认的非空差异同批 | 定位待核验字段，新增与更新均未生效 | AC-22 |
| 预览命中的发布版本随后变更，或预览未命中的可靠标识现在可匹配 | 整批退回，返回预览过期，保留之前已生效的记录 | AC-23、INV-07 |
| 同批两个相同发布标识，人数分别为 3 和 5 | 两行人数冲突，整批退回 | AC-26 |
| 已有发布的某字段为空，新文件提供非空值 | 在预览中逐字段核验，整批成功后补录并保留核验依据 | AC-21/22、B3 |
| 两个可靠标识分别指向不同已有发布 | 定位标识及冲突行，整批退回，保留原有发布和标识关系 | REQ-02、B3 |

### 当前验收逐项映射

| AC | 计划位置与验证 | Done 条件 |
| --- | --- | --- |
| AC-02 | 四份文件保存映射、预览、提交、批次行与招聘发布 API；解析集成与浏览器流程。 | 两种格式校验与提交业务结果一致，页面可核对来源渠道、取得时间与出处，空人数、空原始发布日期显示为未知。 |
| AC-18 | 预览与批次行 API、参数化行校验与 MySQL 8.4 前后查询。 | 三行错误可逐项定位，正式记录前后相同。 |
| AC-19 | 上传、提交、批次详情；同文件串行、并行、丢失响应重试，另文件包含相同发布。 | 同范围同成功文件只写一次并返回原批次；另外文件的同内容记录归为跳过。 |
| AC-20 | 发布识别规则、预览和招聘发布 API。 | 有出处无标识可导入并警告，企业岗位同名而标识不同保留为两条。 |
| AC-21 | 核验、提交、批次行与招聘发布详情；数据库断言和浏览器流程。 | 只更新确认的人数，学历保留，获准的核验依据和更新结果可查。 |
| AC-22 | 提交与批次行 API，组合有效新增及未核验更新。 | 整批退回，问题定位字段，无新增和更新生效。 |
| AC-23 | 提交 API 和 MySQL 8.4 双连接并发测试，覆盖既有发布变化与预览未命中标识被并发创建。 | 返回预览过期，提示重新核对；并发已经生效的记录保留。 |
| AC-24 | 上传、映射示例及重传预览、批次行、招聘发布详情；检查正式表、预览与结果存储、临时目录、日志及响应。 | 只留下获准的结构化数据、来源、出处和脱敏片段；合成联系信息未持久留存或展示。 |
| AC-25 | 网关、用户权限接口和全部导入及查询 API；覆盖越权读取示例或修改映射、无效、过期、撤销的 JWT，错误角色、不同范围、受限来源及预览后撤权。 | 超权请求被拒绝，批次、正式记录、字段内容及存在性未泄露。权限服务故障时数据服务禁止提交并保持正式数据原样。 |
| AC-26 | 预览和批次行 API，同批冲突参数化测试与真实数据库前后断言。 | 定位同批冲突的两行和人数，整批退回，正式记录前后相同。 |
| AC-27 | XLSX、UTF-8 CSV × 标准、异名表头，四次独立重置数据与授权。 | 四份文件的获准示例与目标字段对应，映射后的校验、拟提交变更及入库业务结果一致。重名列按位置独立选择，重复非空目标被拒且原映射、修订号和预览资格保持原值，修正后可保存。 |
| AC-28 | 保存不完整映射并校验，再用完整映射校验行值缺失的文件。 | 分别定位到目标字段、行号与字段，两批都不能提交，正式数据无写入。 |
| AC-29 | 分析缺项参数化测试，经预览、提交、结果与发布查询验证。 | 入库条件满足即成功，逐项显示四个分析字段中实际缺少的项，缺失日期为未知。 |
| AC-30 | 双页面修改已保存映射，提交旧修订号，再用同一文件生成新预览。 | 旧提交被拒且正式数据无写入，受影响的更新须重新核对出处和填写依据，完全相同的核验可沿用。 |
| AC-31 | 从授权最近任务分别打开已提交、退回批次。 | 可核对文件名、批次标识、处理时间、状态与两批的逐行结果，已提交批次显示导入成功且发布可查。 |

### 后续验收追踪

以下 AC 的测试入口供各里程碑评审，当前交付以人工导入的 15 项 AC 验收。

| AC | 后续验证入口与行为 |
| --- | --- |
| AC-01 | 授权集成测试验证教师仅访问本校和获准统计。 |
| AC-03 | 使用合成文件及模拟来源完成接入、统计、抽取和课程流程联测，留存结果。 |
| AC-04 | 统计 API 测试同次发布去重、已知人数与缺失人数分别计算。 |
| AC-05 | 抽取与候选复核测试验证直接采用、同义批量确认及存疑保留。 |
| AC-06 | 覆盖判定表格测试验证待核实、已覆盖与未覆盖状态及依据。 |
| AC-07 | 证据展示授权测试覆盖教师片段或汇总，以及专业负责人的原始渠道核验。 |
| AC-08 | 课程流程集成测试验证审批通过后正式课程更新。 |
| AC-09 | 课程流程集成测试验证退回理由、修改重提及正式课程在再审批前保持原内容。 |
| AC-10 | 审计查询集成测试验证审计员的全量只读能力。 |
| AC-11 | 抽取集成测试区分临时失败的一次自动重试和成功无结果。 |
| AC-12 | 统计 API 测试验证企业、岗位同名但标识不同分别计数并标记疑似。 |
| AC-13 | 定期接入与查询集成测试验证单来源暂停原因、覆盖缺口和其他授权路径持续可用。 |
| AC-14 | 数据接入与教师展示联测验证获准留存和证据脱敏。 |
| AC-15 | 每个真实渠道独立核对数据范围、用途和周期，保留启用验收记录。 |
| AC-16 | 课程及技能点维护和覆盖分析联测，核对分析使用正式课程内容。 |
| AC-17 | 接入状态测试验证按审批范围恢复，并保留之前暂停原因。 |

- 后续 `tasks.md` 的每个交付切片引用本方案小节和对应 AC。测试命名直接使用验收编号和规格中的行为描述，例如 `AC-23 预览后发布变化导致整批退回`。先观察失败，再完成实现与验收，评审检查 `Spec AC → Plan 行为与接口 → Tests 结果 → Code 责任模块`。
- 事务故障注入覆盖 `INV-07`。在成功写入部分正式数据后触发数据库异常，并覆盖只回滚失败语句的锁等待超时，断言发布、来源证据、核验结果及成功文件键一起回滚。随后用同批次重试，确认只在成功事务落地后返回成功结果。

## 6. 实施路径与风险限制

### 端到端里程碑

| 阶段 | 可运行切片 | 阶段出口 |
| --- | --- | --- |
| M1 字段映射与导入 | 经网关登录、下载模板、上传文件、保存本批映射、校验预览、提交并从最近任务查询结果。四组合成文件独立验收。 | AC-02、AC-18、AC-27、AC-28、AC-29、AC-31 通过，覆盖成功与退回结果。 |
| M2 重复识别、核验及映射修订 | 验证重提原文件、重复线索、更新核验、修改映射和重新校验。 | AC-19、AC-20、AC-21、AC-22、AC-26、AC-30 通过，并验证 B3 已确认的空值补录和双标识冲突。 |
| M3 并发、撤权与依赖故障验收 | 使用两个用户会话覆盖并发、预览后撤权、身份服务不可用、限流、响应丢失和隐私样本。验证错误从网关传至页面、事务及幂等记录一致，停用 AI 和课程服务时导入链路仍可运行。 | AC-23/24/25 通过，回归映射示例、改映射权限、重传保护及全部 15 项当前 AC，记录 B1–B5 对上线的限制。 |

### 版本适配与验证门槛

| 项目 | 约束与检查 |
| --- | --- |
| 本地构建与联调 | 前后端在宿主机构建。Compose 提供 MySQL 8.4/InnoDB 的 `user_db` 和 `data_db`、Nacos、Redis 以及端到端验收的 Nginx 同源入口。从项目根执行 `docker compose -f deploy/compose.yaml config --quiet`，启动后分别以两个业务账号核对库权限。Vite 和 Nginx 均将 `/api` 转发至网关，通过前端入口核验登录和批次请求。 |
| Java 8 / Maven | 五个后端服务使用 Java 8 编译、测试和运行。宿主机使用实际 JDK 8，发行版和更新号可不同。从项目根执行仓库 Wrapper `./backend/mvnw -v`，确认 Maven 3.9.16 和 Java 1.8，再运行 `./backend/mvnw -f backend/pom.xml verify`。用 JDK 8 的 `javap -verbose` 检查各服务入口类的 major version 为 52。数据对象使用普通 Java 类，Bean Validation/Servlet 使用 Boot 2.7 对应的 `javax.*` API。 [Spring Boot 2.7 系统要求](https://docs.spring.io/spring-boot/docs/2.7.x/reference/html/getting-started.html) · [Maven 版本履历](https://maven.apache.org/docs/history.html) |
| Spring / 网关 | `backend/pom.xml` 聚合当前网关、用户、数据三个模块，统一管理 Spring Boot 2.7.18 与 Spring Cloud 2021.0.9 BOM。使用 Wrapper 的 `help:effective-pom` 和 `dependency:tree` 核对最终版本。网关使用其中的 Gateway 3.1.9（WebFlux、Reactor Netty）。Spring Security 用 Boot BOM 管理的 5.x 系列，以 Java 8 跑 JWT 签发、签名验证、路由和 Redis 限流联调。生产补丁及支持待 B5 确认。 [Spring Cloud 兼容公告](https://spring.io/blog/2023/12/20/spring-cloud-2021-0-9-aka-jubilee-is-now-available/) · [Spring Cloud 2021.0.9 组件与限流](https://docs.spring.io/spring-cloud/docs/2021.0.9/reference/htmlsingle/) |
| 持久化与映射 | 使用 MyBatis Spring Boot Starter 2.3.x 和兼容 MySQL 8.4、Java 8 的 MySQL Connector/J。以实际 JDK 8 验证连接、事务与类型映射，首次兼容性验证通过后将选定的驱动补丁版本固定在 POM 中，当前端到端链路使用用户库与数据服务库。MapStruct 1.6.3 用作 Maven 注解处理器，未映射的边界字段触发编译检查。 [MyBatis 版本矩阵](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/) · [Connector/J 兼容矩阵](https://dev.mysql.com/doc/connector-j/en/connector-j-versions.html) · [MapStruct Maven 配置](https://mapstruct.org/documentation/installation/) |
| Nacos / Redis | Nacos Server 和 Java SDK 拟使用同一 2.5.5 版本。通过官方 Java SDK 接入发现和非敏感配置，网关读取实例订阅快照；与 Spring Cloud Alibaba Starter 方案相比，直接接入需少量发现装配，但可避免叠加版本矩阵与 BOM。验收 Java 8 下的启动注册、服务发现、Redis 连接和限流故障处理。 [Nacos 2.5.5 发布说明](https://github.com/alibaba/nacos/releases/tag/2.5.5) · [Nacos 2.5 Java SDK](https://nacos.io/docs/v2.5/manual/user/java-sdk/usage/) |
| 文件与测试 | Excel 使用支持 Java 8 的 Apache POI 5.x，CSV 使用明确支持 Java 8 的 Apache Commons CSV 稳定补丁。经首次 Java 8 兼容性验证后，将需显式选定的解析与测试依赖补丁写入 POM，并核对解析后的传递版本，JUnit 5 与 Mockito 4 优先用 Boot BOM。用两种格式的解析契约和受限文件测试验证，规模阈值待 B4。 [Apache POI Java 要求](https://poi.apache.org/help/faq) · [Apache Commons CSV Java 要求](https://commons.apache.org/proper/commons-csv/) |
| 前端与浏览器验证 | 宿主机使用 Node 24.x 和 pnpm 12.22.0。`frontend/package.json` 设置 `engines.node` 为 `24.x`、`packageManager` 为 `pnpm@12.22.0`。首次生成并提交 `frontend/pnpm-lock.yaml` 后，在干净工作区使用 `pnpm --dir frontend install --frozen-lockfile` 恢复 Vue 3、Vite 8 等依赖，运行 `pnpm --dir frontend run typecheck` 和 `pnpm --dir frontend run build`。选用相容的 Vitest 与 Playwright，CI 使用受 Playwright 支持的浏览器运行环境。 [Vite 8 Node 要求](https://vite.dev/blog/announcing-vite8) · [Vitest 兼容要求](https://vitest.dev/guide/) · [Playwright 系统要求](https://playwright.dev/docs/intro) |

2026-11-27 本机核对结果为 OpenJDK 8u514、可在该 JDK 运行的 Maven 3.9.16、Node 24.22.3、pnpm 12.22.0，Docker 引擎可连接。各任务的项目构建结果在执行时记录。

- 人工导入采用同步解析和 `data_db` 本地事务。Redis 限流、注册发现、服务鉴权属于当前网关链路。RocketMQ、XXL-Job 和对象存储在对应需求明确后按 Java 8 客户端或执行器兼容性单独验证，避免为人工导入增加分布式事务、异步队列或原文件持久化。

## 附录 · 独立 HTML 原型

[当前版本](prototype-manifest.md#当前版本)从磁盘加载登录页及七个业务模块，使用本地合成数据。正式 Vue 的会话、人工导入和发布查询沿用第 3 节的 REST 契约。逐字段核验已有网关和后端实现，正式 Vue 接入及验收见 T082–T088。[原型设计](prototype-plan.md#新版实际设计) · [接入与验收状态](prototype-interface-review.md)

### 独立 HTML 原型的 AI 演示

P-AI-01、P-AI-02 使用随页面加载的本地脚本与合成数据。系统管理第四个页签维护模型，顶栏提供五角色分析入口。每次运行先按当前会话角色限制分析主题、对象和输入字段，回查时核对角色。会话保存配置和结果快照，重置演示时清空。正式服务的模型接入选型仍见 O-03。

原型中的 AI 语义匹配、置信度、样例数量、识别率及处理耗时仅用于离线演示。正式人工导入以同名匹配和人工映射满足 AC-27。

## 正式八页交付增量

以独立环境中的真实网关、服务、MySQL、可重置验收数据和获准模型服务验收 AC-33 至 AC-37。正式会话继续使用内存令牌，整页刷新经重新认证返回原深链接。正式菜单及数据请求按角色裁剪；服务端逐操作重检角色、范围、来源用途。禁止用演示身份取得正式权限。

1. 登录、授权范围和分步人工导入复用当前接口；页面复用原型品牌、导航及响应式布局。
2. 统计与岗位证据由服务端按相同授权过滤后聚合、分页，指标取全量记录。
3. 管理配置、审计、模型任务独立授权；仅将获准字段发送到批准的端点。调用失败保留任务状态。
4. 建议、课程审批和报告发布用数据库版本与事务约束状态转换，跨会话读取已提交结果。报告下载执行发布状态和范围检查。

每阶段先定义契约，再以失败测试驱动实现。发布前覆盖空态、越权、过期修订、故障与真实浏览器操作。

### AC-34 查询契约

数据分析员通过 `GET /api/scopes/{scopeId}/industry-analysis` 查询。可选参数 month（YYYY-MM）、region、jobFamily 精确匹配；page 与 size 遵循发布查询分页规则。响应包含 publicationCount、knownHeadcount（十进制字符串）、missingHeadcountCount、按月发布数 trend、已确认技能的去重发布数 skills，以及当前页岗位 items；汇总与岗位使用同一事务快照及字段出处授权。缺少原始日期、未经审核的岗位族分别单列。参数错误为 400，未登录为 401，角色或范围不符为 403。来源用途收紧后重新查询立即生效。

教师和专业负责人通过独立只读路径 `GET /api/scopes/{scopeId}/teaching-analysis` 使用相同筛选与指标。用户服务复核当前教学角色与范围，数据服务再按来源的教学用途字段与可显示字段取交集，仅展示允许教学查看的岗位名称、月份、地区、人数、技能与脱敏岗位片段；每个来源初始教学授权为空。该接口不返回企业、原始链接、发布编号和原始出处。

### AC-35 全局授权与审计契约

用户服务负责 `GET /api/scopes/{scopeId}/access/accounts`、`PUT /api/scopes/{scopeId}/access/accounts/{userId}` 与 `GET /api/scopes/{scopeId}/access/audit`。管理员可修改自己管理范围内账号的完整角色和范围集合，PUT 携带 version、roles、scopeIds。全局角色影响账号所有范围，目标变更前后的全部范围均须由操作者管理。授权记录以版本控制防止覆盖，并与审计同事务写入。管理员和审计员可在授权范围读取审计。认证失败 401，越权 403，版本过期 409，非法角色、范围或版本格式 400。

来源用途以 `GET /api/scopes/{scopeId}/source-policies` 查询，`PUT /api/scopes/{scopeId}/source-policies/{sourceId}` 在同一个事务校验修订、更新教学与模型用途并记审计。管理员维护用途，模型输入为获准展示字段与模型字段的交集，既有来源的模型字段为空。已确认技能与岗位族绑定发布修订，标签审批只允许从该操作人可见的证据字段确认。

模型与课程业务分别使用 ai-service/ai_db 和 curriculum-service/curriculum_db。对外经网关与 data-service 确认当前权限和字段出处，内部调用使用双向 TLS，接收方仅信任 data-service 身份。模型配置仅接受管理员选择的获准模型与 TokEasy HTTPS 端点；运行时从 TOKEASY_API_KEY 读取密钥。模型调用失败时保留任务失败原因。成功结果关联任务发起人、授权范围、输入发布版本、模型配置版本和时间。

模型配置使用 `GET/PUT /api/scopes/{scopeId}/model-config`，PUT 携带旧版本。分析员在岗位证据上通过 `POST /api/scopes/{scopeId}/analysis-tasks` 提交 publicationId 和 requestId，服务端重建允许发送的字段。相同请求返回已有任务，禁止以相同请求标识替换输入。GET 同路径列出本人的历史，依据撤权时隐藏对应结果。真实测试模型为 deepseek-v4.1-flash，获准 origin 为 https://tokeasy.ai。

### AC-36 建议与课程审批契约

教学角色联查岗位时按教学用途投影，专业负责人据可见岗位证据创建专业建议。负责人以 version、决定、理由及可选课程名称裁决建议；采纳且涉及课程时在同一事务生成范围内教师待办。教师首次编辑认领草稿，之后仅认领人可编辑提交。负责人在另一会话审核，退回须填写理由，批准时比较草稿基于的课程版本并写入生效版本。GET 读取授权范围的建议、草稿或生效版本，POST 创建建议，PUT 使用版本及动作，过期或状态冲突返回 409，越权返回 403。

### AC-37 报告发布与导出契约

分析员编制自己的草稿并提审，专业负责人退回或批准发布。已授权范围内的校内用户读取发布稿，PDF 下载端点再次校验角色、范围和发布状态。校内成果台账导出已发布记录。每次写入在业务事务中记录操作人、动作、原因、版本与 UTC 时间。

范围资源为 `suggestions`、`course-drafts`、`courses`、`course-audit` 和 `reports`。草稿与报告的 PUT 以资源 ID 寻址，成功回执包含新版本。GET `reports/{id}/pdf` 返回已发布稿或 404，GET `reports/export` 返回本范围的 UTF-8 CSV。课程记录保存在 curriculum_db，报告与报告审计保存在 data_db。[运行说明与逐页验收](deploy/workspace-acceptance.md)

AC-34 看板补充展示。沿用同一次筛选和字段授权投影，在分页前计算可见企业名称去重数、区域发布数和岗位族趋势。按原始发布日期保留月汇总；单月走势可下钻到日。缺失日期单列，AI 协同判定依据缺失时显示待核实。教学投影未返回的字段不参与对应统计。
