> **旧版人工导入迁移记录** · MIG-01 至 MIG-04 记录旧版人工导入页面向正式 Vue 的迁移及当时的验证范围。新版八页原型与正式系统的关系见[原型交接](prototype-manifest.md#当前版本)与[接口对照](prototype-interface-review.md)。

# 人工导入原型迁移报告

## 1. 迁移快照

[已确认] 实施日期为 2026-12-04（Asia/Shanghai）。执行模式为「执行修改」，迁移与验证状态为 `DONE_WITH_CONCERNS`，报告内容状态为 `COMPLETE`，文件写入状态为 `WRITTEN`。用户在收到实施结果后单独批准保存本报告。

[已确认] 范围为 `MIG-01–04` 的最小隔离方案，追溯到 `SCN-01`、`REQ-01/02`、`AC-02/18–26` 和原型调整 `CHG-01/02`。本批以实际覆盖的 `AC-02/18/24/25` 和已批准的页面交互取证，其他验收标准按后续任务推进。基线为 `main@b5386fe`，源 HTML 为工作树中的调整版，Git blob 为 `4348bf3bc810c09102ae969e4ec00c1eea51f14d`。 [源 HTML](prototype/manual-import/index.html) · [调整结果](adjustment-result.md) · [验收规格](spec.md#L169)

[观察] 工程位于 `frontend/`，使用 Vue `3.5.46`、Vue Router `4.6.5`、Pinia `3.0.4` 和 Vite `8.3.8`。验证使用 Node `24.22.3`、pnpm `12.22.0` 和 Playwright `1.65.1` 的 Chromium。 [依赖声明](frontend/package.json)

## 2. 改前基线

| 基线项 | 取证结果 |
|---|---|
| 工作树 | [观察] 批次详情、导入 Store、导入测试及多处后端文件已有改动，原型目录未跟踪。实施前后比对了既有差异、暂存区、原型和锁文件。 |
| 路由和构建 | [观察] 正式入口为 `/login`，业务页面位于 `/scopes/:scopeId`。改前类型检查、构建及 136 项 Vitest 通过。 |
| 主流程和接口 | [观察] 独立双库沙箱以现有服务 JAR 和本机镜像运行。正式流程通过 Nginx HTTPS 验证，并经 Vite 复验同源网关。原版 T060 跑通 Excel 后，CSV 的数据库重置触发外键约束。临时副本仅补齐清库顺序，改前双格式回归通过。 |
| 服务与数据隔离 | [观察] 本轮 Compose 项目为 `forcast-m1-e1b009aa`，使用独立 MySQL 卷、合成账号和样本。HTTPS、网关和 Vite 分别绑定回环端口 `18443`、`18081` 和 `15173`。浏览器 Local Storage、Session Storage、IndexedDB 和 Cookie 实测为空。 |

[观察] 既有路由与复跑要求可从源码核对。 [正式路由](frontend/src/router/index.ts) · [T060](tasks.md#L518) · [既有 Playwright 用例](frontend/tests/e2e/manual-import.spec.ts#L190)

## 3. 原型 HTML 盘点

| 原型区域 | 动作与状态 | 数据与资源 |
|---|---|---|
| `#login` · `SCR-01` | 登录、授权范围、失败、过期及退出 | 真实同源会话接口 |
| `#imports` · `SCR-02` | 选文件、上传等待、批次列表和退回重选 | 12 个登记样本、按文件名匹配及模拟延迟 |
| `#batch` · `SCR-03` | 预览、行决定、差异、字段核验、提交和退回 | 批次、核验、提交与外部变更使用浏览器内合成数据 |
| `#publications` · `SCR-04` | 招聘发布、未知值、出处、详情展开与回焦 | 发布、来源批次、版本及核验历史使用合成数据 |

[观察] CSS 和脚本内联于单文件。原型与本批验证使用相同的四个目标视口 `1440×900`、`768×1024`、`390×844`、`320×640`。 [原型交接](prototype-manifest.md#人工导入历史版本) · [状态与调整证据](adjustment-result.md)

## 4. 落点映射

[已确认] `ROUTE-02–04` 均挂在 `/prototype/manual-import/scopes/:scopeId`。带授权范围的深链接经现有守卫进入，共用页头和会话。新业务页面采用独立视图、局部样式和页面状态。

| 迁移项 | 原型追踪 | ROUTE | COMP 与复用 |
|---|---|---|---|
| `MIG-01` | `SCR-01 · FLOW-01 · STATE-01/02` | `ROUTE-01` `/login` | `COMP-01` 复用登录页、会话 Store 和授权范围守卫 |
| `MIG-02` | `SCR-02 · FLOW-02/04 · STATE-03–06/08/09/16 · CHG-01` | `ROUTE-02` `/imports` | `COMP-02` 新批次列表视图，复用批次状态、错误组件和导入服务 |
| `MIG-03` | `SCR-03 · FLOW-02–04 · STATE-07–13/17/18 · CHG-01` | `ROUTE-03` `/imports/:batchId` | `COMP-03` 新批次预览与结果视图，复用行问题、字段标签和导入服务。完整字段核验另见第 9 节 |
| `MIG-04` | `SCR-04 · FLOW-04 · STATE-13–15 · CHG-02` | `ROUTE-04` `/recruitment-publications` | `COMP-04` 新招聘发布视图，复用字段标签和发布服务。详情以 `publicationId` 定位 |

## 5. 接口映射

| 标识与 MIG | 接口与既有封装 | 状态和边界 |
|---|---|---|
| `API-MAP-01` · `MIG-01` | `POST/GET/DELETE /api/session`，经既有会话服务和认证逻辑 | [已确认] 已复用真实登录和路由守卫。会话查询、注销及撤销后的访问另经网关实测 |
| `API-MAP-02` · `MIG-02/03` | 既有批次上传、列表、详情、行分页和提交 API | [已确认] 已对接。上传沿用 `FormData.file`，提交沿用整批预览的 `{ revision }`，以服务端响应定位批次和问题 |
| `API-MAP-03` · `MIG-03` | `PUT /api/scopes/{scopeId}/import-batches/{batchId}/confirmations` | [已确认] 后端及网关已有契约，正式前端接入归属 `T082–T088`。原型核验为内存 Mock |
| `API-MAP-04` · `MIG-04` | 既有招聘发布列表及详情 GET | [已确认] 已对接真实分页、字段及获准出处。批次行返回的 `publicationId` 支持打开对应发布 |

[已确认] 请求沿用项目同源客户端。 [会话服务](frontend/src/services/session.ts) · [导入服务](frontend/src/services/imports.ts) · [发布服务](frontend/src/services/publications.ts) · [核验接口](backend/data-service/src/main/java/com/yt/data/controller/ConfirmationController.java#L38)

## 6. 修改文件

| 文件 | 用途与追踪 |
|---|---|
| `frontend/src/router/index.ts` | [已确认] 在原路由表追加独立父路由及三个子路由，共 9 行。对应 `MIG-01–04` |
| `frontend/src/pages/manual-import/ManualImportLayout.vue`、`workspace.ts`、`WorkspacePagination.vue` | [已确认] 提供隔离导航、局部样式、请求状态和分页。对应 `MIG-02–04` |
| `frontend/src/pages/manual-import/BatchesPage.vue`、`BatchPage.vue`、`PublicationsPage.vue` | [已确认] 实现导入列表、批次预览与结果、招聘发布与出处。对应 `MIG-02–04` |
| `frontend/src/pages/ManualImportMigration.test.ts` | [已确认] 先记录 5 项预期失败，再验证登录返回、两种文件上传、退回定位和详情焦点。对应 `MIG-01–04` |

[观察] 实施后的工作树核对与改前基线一致，除本批路由增量、新视图和新测试外，已有跟踪差异、暂存区、原型及锁文件的指纹一致。

## 7. 前后对比

| 维度 | 改前 | 改后及证据 |
|---|---|---|
| 行为 | [观察] 原型按登记文件名生成合成批次，正式入口已有真实导入 | [观察] 隔离入口发送真实文件，按服务端回执驱动加载、预览、整批提交、退回恢复和发布展示 |
| 视觉与可访问性 | [观察] 原型中的步骤提示与焦点调整已获批准 | [观察] 新视图提供文件与批次进度、窄屏重排，详情加载后聚焦标题，收起返回触发按钮 |
| 文件与追踪 | [观察] 四页 HTML 由 hash 导航，正式应用由 Vue Router 管理 | [观察] 流程按 `MIG/ROUTE/COMP/API-MAP` 映射到独立 Vue 路由和既有接口服务 |

[观察] 截图取自合成数据沙箱。 [改前正式页面](/home/neil/.codex/visualizations/2026/12/04/01a24024-320d-7091-a7e1-e0533056b440/manual-import-existing-desktop.png) · [改后桌面批次预览](/home/neil/.codex/visualizations/2026/12/04/01a24024-320d-7091-a7e1-e0533056b440/manual-import-preview-desktop.png) · [改后窄屏发布详情](/home/neil/.codex/visualizations/2026/12/04/01a24024-320d-7091-a7e1-e0533056b440/manual-import-publication-mobile.png)

## 8. 验证与回归

### 构建与静态检查

[观察] 改前、改后均通过 `pnpm --dir frontend run typecheck`、`pnpm --dir frontend run build` 和 `git diff --check`。`pnpm --dir frontend exec vitest run` 从 136 项通过增至 141 项通过，包含 5 项迁移用例。构建输出放在独立临时目录。

### 前端既有回归

**`PASS`**。[观察] 改前、改后均运行 T060 的临时兼容副本，流程断言相同。原版重置在现行数据库中阻塞于 `publication_field_source` 外键，临时副本仅在删除批次来源前依次清理 `import_field_change`、`publication_identifier`、`publication_field_source` 和 `successful_import`。仓库中的 T060 测试未产生本轮差异。 [T060 用例](frontend/tests/e2e/manual-import.spec.ts#L45)

### 接口连通回归

**`PASS`**。[观察] 同一独立沙箱实测 Nginx HTTPS 和 Vite 同源代理。登录、会话查询、注销返回 `200/200/204`，撤销后查询返回 `401`。两个格式均实测上传 `201`、整批提交 `200`、无效批次 `422`，并按行分页定位第 `8`、`45`、`92` 行。退回前后正式记录相同。同范围教师和其他范围分析员的既有流程请求被拒绝。新入口另测同范围教师返回 `403` 且响应无批次 ID、行问题或批次链接。

### 新入口端到端

**`PASS`**。[观察] Chromium 在 `1440×900` 和 `390×844` 验证 Excel，在 `768×1024` 和 `320×640` 验证 CSV。覆盖登录返回、空列表、上传、整批生效、批次到具体发布、浏览器前进和返回、出处折叠、标题聚焦、收起回焦、未知人数和原始发布日期、退回重选及窄屏横向溢出。另实测上传和提交等待期间按钮禁用，每次显式提交只产生一次 POST。控制台与网络记录无意外错误，预期失败获得相应反馈。

## 9. Mock、缺口与限制

- [已确认] 本批隔离视图使用真实接口。登记样本、模拟并发和合成发布仍作为原型及测试证据。迁移单测中的响应替身与真实浏览器证据分别记录。 [原型 Mock 边界](prototype-manifest.md#人工导入历史版本)
- [已确认] 字段核验、未核验后整批退回的前端路径及完整重复文件交互由 `T082–T088` 验收。当前迁移视图沿用 `READY` 提交路径，状态按服务端批次回执展示。 [核验任务](tasks.md#L662)
- [已确认] 招聘发布的全量关键词查询、来源批次精确回链、记录版本和核验历史需要新增或扩展契约。当前返回按钮使用实际来路，界面展示既有 DTO 中的获准字段与出处。 [发布 DTO](frontend/src/api/types/publications.ts#L16)
- [观察] `AC-24` 本批新界面的证据覆盖获准字段和展示范围。正式留存、并发与完整系统验收沿用既有任务。 [验收计划](plan.md#L294)

## 10. MIG 最终状态

| MIG | 最终状态 | 完成依据 |
|---|---|---|
| `MIG-01` | `Completed` | [已确认] 受保护地址经真实登录返回，会话和授权范围回归通过 |
| `MIG-02` | `Completed` | [已确认] 真实双格式上传、列表及退回重选通过 |
| `MIG-03` | `Completed` | [已确认] 本批批准的预览、`READY` 提交、批次结果及行问题定位通过 |
| `MIG-04` | `Completed` | [已确认] 真实分页、发布详情、出处、来路和键盘焦点通过 |

## 11. 文档同步与清理

[已确认] 本批使用既有业务规则和接口契约。权威 `spec.md`、`plan.md`、任务清单和上游原型产物继续作为依据。若拟扩展招聘发布契约，按 SDD 流程先评审后实施。 [项目宪法](.codex/rules/constitution.md)

[观察] 已关闭本轮浏览器上下文和 Vite 实例，移除自建 Compose 项目、独立数据卷和临时目录，确认 `15173`、`18081`、`18443` 端口释放。本轮浏览器存储为空。临时测试副本曾意外触发本地依赖清理，已从本地缓存按冻结锁文件恢复，下载 0 项。恢复后 141 项测试通过，锁文件指纹与基线一致。

## 12. 下一阶段

[已确认] 本批可通过 `/prototype/manual-import/scopes/:scopeId/imports` 进行展示和评估，使用获准的测试范围及既有同源服务环境。把字段核验交给 `T082–T088`，把发布查询和来源字段的新增契约交给 SDD 裁决。另行维护 T060 沙箱数据库重置顺序，可使原版用例直接在现行数据库上复跑。 [核验任务](tasks.md#L662) · [T060 复跑入口](tasks.md#L533)

---

# 产业人才智库八页原型迁移（2026-12-08）

## 1. 迁移快照

[已确认] 模式为「执行修改」。用户批准将登录和七个业务主页迁入 `frontend/`，验收后单独批准将本节追加至既有报告。迁移与验证 `DONE`，报告内容 `COMPLETE`，写入 `WRITTEN`，既有前端回归 `PASS`，接口连通回归 `PASS`。八项完成状态均指本次原型迁移。正式业务的里程碑继续按规格执行。[范围边界](spec.md#范围边界) · [技术方案](plan.md#附录--独立-html-原型) · [现行任务](tasks.md)

[观察] 工作树基于 `main@2ca239d`，源入口 Git blob 为 `4bee7e4d90637d1ef36512c06f4e63e7acd818a4`。前端使用 Vue 3.5.46、Vue Router 4.6.5、Pinia 3.0.4、Vite 8.3.8。验证使用 Node 24.22.3、pnpm 12.22.0、Playwright 1.65.1，以及本机 Chromium 和 Chrome。工程治理依据为[实际宪法](.codex/rules/constitution.md)和[项目执行协议](AGENTS.md)。

## 2. 改前基线

| 基线项 | [观察] 本轮取证 |
|---|---|
| 工作树 | 前后端、路由守卫、服务封装、测试和本报告均已有未提交内容。已记录路径与内容指纹，另存路由文件的改前副本供差异核对。 |
| 入口与构建 | 正式入口为 `/login`，授权页面位于 `/scopes/:scopeId`，另有 `/prototype/manual-import/scopes/:scopeId`。改前访问 `/prototype/talent` 被送至正式登录页。类型检查、构建、208 项 Vitest 均通过。 |
| 页面与接口 | 改前 32 项浏览器用例通过，覆盖双格式导入、核验、撤权、并发和故障恢复。Nginx HTTPS 和 Vite 均通过现有网关取数。旧版独立导入前缀的登录、批次与发布导航另用同版构建产物核对。 |
| 环境与数据 | 使用新建项目 `forcast-m3-dafd522a`、独立 MySQL 双库及 Redis、合成账号和专用证书。回环 HTTPS、Vite、网关端口分别为 47423、52863、49381。浏览器初始 localStorage、sessionStorage 和 Cookie 均为空。构建、测试输出和截图使用本轮临时目录。 |

## 3. 原型 HTML 盘点

[观察] 单一 HTML 入口加载七个业务脚本、局部图标、Chart.js、品牌图、登录纹理和报告封面。八页用地址片段导航，演示账号、角色、筛选、样例批次、课程草稿、模型及分析历史在本地工作。盘点及对比视口为 1920×1080、1440×900、768×1024、390×844、320×640。原版七项 Node 检查及一项离线浏览器检查通过。[源入口](prototype/index.html) · [页面与旧标识对照](prototype-brief.md#新版页面与旧编号) · [原型设计](prototype-plan.md#新版实际设计)

## 4. 落点映射

[已确认] `ROUTE-05` 是新增的 Vue 路由 `/prototype/talent`，`COMP-05` 是其独立工作区。表中片段可接在该路由后。工作区按需加载，共用原型的页面模板与图形资源，Shadow DOM 隔离样式与事件。正式入口沿用原有会话 Store 与授权守卫。新版没有上游编号的页面以原片段追踪，旧编号沿用原义。[路由](frontend/src/router/index.ts) · [Vue 工作区](frontend/src/pages/talent/TalentWorkspace.vue)

| MIG | 源片段、页面与操作 | 关联场景、流程和状态 | 工程落点 |
|---|---|---|---|
| MIG-05 | `#login` 登录、错误提示、会话恢复；正式账号入口 | SCR-01、FLOW-01、STATE-01/02 对应的进入与拒绝分支；正式授权见 AC-25 | COMP-05，workspace.js，复用正式登录页 |
| MIG-06 | `#dashboard` 看板、筛选、下钻、导出 | SCN-02 / REQ-04；周期、区域和岗位族筛选状态 | COMP-06，insights.js |
| MIG-07 | `#analysis` 三个页签、岗位与证据 | SCN-02/03、部分 SCR-04 / FLOW-04；有结果与空态 | COMP-06，insights.js |
| MIG-08 | `#advice` 建议分类、依据、生成课程草稿 | SCN-05；建议选中、依据弹窗、已有草稿 | COMP-07，workflows.js |
| MIG-09 | `#courses` 课程、编辑、退回、重提、审批 | SCN-04 / REQ-06/07；草稿、待审、已退回、已通过 | COMP-07，workflows.js |
| MIG-10 | `#imports` 七种来源、映射、核验、提交、回查 | SCR-02/03、部分 SCR-04；FLOW-02–04；与 STATE-03/07/09/11/13 有对应的预览、核验、退回及结果 | COMP-07，workflows.js，正式文件复用既有批次页 |
| MIG-11 | `#reports` 报告切换、阅读、文本导出与成果台账 | SCN-06；选中报告、阅读弹窗、下载 | COMP-08，office.js |
| MIG-12 | `#admin` 账号、标签、数据源、模型及审计视角；各业务页顶栏 AI | SCN-01/03、P-AI-01/02；模型启用、角色选项、结果、历史与重置 | COMP-08/09，office.js、ai-view.js、ai.js |

## 5. 接口映射

| API-MAP | MIG 与数据线索 | [已确认] 对接状态及数据边界 |
|---|---|---|
| API-MAP-05 | MIG-05/10，正式账号及授权范围 | 已对接现有接口。进入原 Vue 会话流程，复用 `session.ts` 与 Pinia。原 `POST/GET/DELETE /api/session` 负责登录、查询和注销。演示角色不提供正式凭据。 |
| API-MAP-06 | MIG-10，正式招聘文件与批次 | 已对接现有接口。「正式文件导入」复用 `ImportListPage`、`ImportBatchPage` 与 `imports.ts`。模板、上传、列表、详情、行分页、映射、预览、逐字段核验及提交沿用原调用。文件用 FormData，映射与核验按原 DTO 提交 revision，批次与分页从服务端读取。 |
| API-MAP-07 | MIG-07/10，招聘发布与出处 | 正式文件结果通过原批次与发布页面调用 `publications.ts` 的列表及详情接口。演示岗位明细取自合成记录，演示标识不传给正式服务。 |
| API-MAP-08 | MIG-05/10，demo 账号、A–G 样例、演示批次 | 占位 Mock。只处理内置样例，按演示规则更新本标签页的批次与看板。正式上传由独立操作入口承接。 |
| API-MAP-09 | MIG-06–09/11/12，统计、建议、课程、报告、管理与 AI | 当前公开后端缺少这些页面所需的完整业务操作。迁移保留本地 Mock，包括模型配置和角色分析，不发起外部模型调用。 |

[观察] 正式请求由既有同源客户端处理鉴权、失败响应和请求标识。当前工作树已含逐字段核验与映射调用，2026-12-05 的历史接口清单应按其记录日期解读。[会话服务](frontend/src/services/session.ts) · [导入服务](frontend/src/services/imports.ts) · [发布服务](frontend/src/services/publications.ts) · [请求封装](frontend/src/api/http.ts)

## 6. 修改文件

| 文件 | [观察] 对应改动 |
|---|---|
| `frontend/src/router/index.ts`、`frontend/src/App.vue` | 增加一条路由、独立工作区布局和登录页的演示导航。路由文件相对已有工作副本仅新增四行。 |
| `frontend/src/pages/talent/` | 八页视图、共享页面元素、隔离样式、合成数据与既有原型静态资源。Chart.js 以局部 ES 模块加载，避免向正式页写入全局 Chart。 |
| `frontend/public/licenses/talent.txt` | 随部署分发原型内 Chart.js 与图标许可。 |
| `frontend/tests/e2e/talent-workspace.spec.ts` | 两项迁移保护测试，核对 AC-25 的授权边界与 AC-02 对应的样例提交回查。 |
| `prototype-migration-report.md` | 依据独立授权追加本节。追加前正文为 12,489 字节，SHA-256 为 `0ad1281708c425ebcaf685aef5a154a1f9d237fb72ba6df16cf0f2d2119640b9`。 |

## 7. 前后对比

| 维度 | 改前 → 改后 | [观察] 证据 |
|---|---|---|
| 行为 | 磁盘 HTML 进入演示 → 也可从正式登录页进入 Vue 工作区；从演示可去正式登录或导入 | 浏览器覆盖登录失败、刷新、前进后退、返回正式页和已登录会话复用。 |
| 视觉 | 原型登录和七张业务页 → 相同视口、标题与图表，登录区和导入区增加正式入口 | 八页各五种视口均无整页横向溢出；证据包有 1440 和 390 像素宽度下的 16 组前后截图。 |
| 文件与样式 | 原型脚本依赖同一文档 → Vue 挂载、独立模块、影子根样式、可注销的事件监听和独立存储键 | 新资源随路由按需加载，正式登录和已有两套路由另做回归。 |
| 追踪 | 旧报告已有 MIG-01–04 → 本轮续用 MIG-05–12 | 原有 SCR、FLOW、STATE 与批准决策保留；详见本节映射表。 |

## 8. 验证与回归

| 验证 | [观察] 步骤与结果 |
|---|---|
| 静态与构建 | 改前、改后均执行 `vue-tsc --noEmit`、`vite build` 和 `vitest run`，构建通过，各 208 项单测通过。编译输出定向至独立目录。 |
| 行为红灯与绿灯 | 改前两项迁移用例因缺少新入口失败。改后将密码断言限定至演示表单，避免测试在异步导航期间填写原登录页。最终仓库套件一次运行 34/34 通过，其中既有 32 项在改前亦全部通过。 |
| 正式主流程 | 真实浏览器经过同源网关，覆盖 Excel/CSV、映射、退回、更新核验、整批提交、最近任务、发布回查、旧修订、并发与撤权。专用环境补齐 Nacos 初始化、配置和按版本排序的库迁移后取得改前基线。 |
| 会话与相邻路径 | 旧版人工导入前缀的批次、发布查询前后均返回 200。正式会话登录与查询 200，注销 204，注销后查询 401。已登录分析员经演示工作区返回正式批次页时，同一会话再次取得 200。 |
| 原型主流程 | E 样例提交后发布数 2,424 → 2,425，已知需求人数 9,195 → 9,198；刷新可回查 SAMPLE-E-01。七种来源均可映射和校验。缺出处与未核验更新均整批退回。 |
| 其他交互 | 城市下钻、岗位证据、课程草稿退回与重提审批、报告切换与阅读、文本下载、各页签、审计视图、搜索空态、窄屏菜单回焦均经浏览器操作。管理员切换模型后，五种角色均能运行并回查各自结果，刷新与重置通过。 |
| 控制台与网络 | 八页在构建产物及 Vite 各完成 40 个页面/视口组合。走查未见页面异常、控制台错误、失败资源、跨源请求或演示触发的业务 API 请求。正式流程另按预期状态码验证。 |

[已确认] 复验可从已安装依赖的 `frontend/` 执行 `pnpm run typecheck`、`pnpm run build`、`pnpm exec vitest run`。真实接口回归在按 T110 准备的专用双库与合成账号环境执行 `pnpm exec playwright test`。下方证据包包括改前改后运行输出、会话状态码、浏览器取证脚本、原型和迁移后的截图与视口记录。[本地验证证据](/home/neil/.codex/visualizations/2026/12/08/01a25464-f0f2-7500-a1f8-0c19b1aabd8c/talent-migration-evidence.zip) · [浏览器用例](frontend/tests/e2e/talent-workspace.spec.ts)

## 9. Mock、缺口与限制

[已确认] 演示账号与密码均为 `demo`。演示使用 `sessionStorage` 的 `forcast.prototype.talent.v1`，刷新可恢复当前标签页的进度，「会话与重新开始」可重置。A–G 样例 CSV 和正式模板分别用于各自的流程。统计、角色切换、课程审批、模型及分析结果均使用教学合成数据。报告导出沿用原型提供的文本格式。[演示数据](frontend/src/pages/talent/data.js) · [本地分析](frontend/src/pages/talent/ai.js)

## 10. MIG 最终状态

[已确认] MIG-05、06、07、08、09、10、11、12 均为 `Completed`。各项在第 4 节对应到来源与落点，在第 7、8 节对应到视口与行为实测。既有前端与正式接口回归均为 `PASS`。Mock 的完成口径限于原型可观察行为。

## 11. 文档同步与清理

[已确认] 业务规格、技术方案、任务清单、后端、既有请求层、鉴权、依赖声明与锁文件均保留改前内容。本轮独立浏览器上下文已关闭，Vite 和基线预览进程已退出，专用 Compose 容器、网络、MySQL 卷已移除，七个回环测试端口已释放。临时密钥、构建和运行文件按本轮归属清理。既有 Vitest 缓存的运行结果由测试工具刷新，保留在已有缓存目录。可复核的日志与截图留在上述证据包。

## 12. 下一阶段

[已确认] 启动前端后，从 `/login` 选择「产业人才智库演示」，或直接进入 `/prototype/talent`。正式账号和实际文件经「正式账号登录」及「正式文件导入」进入既有授权流程。生产统计、课程变更、报告发布及模型服务分别按规格中的后续里程碑或待决项进入 SDD 评审。[七个业务主页对照](spec.md#七个业务主页对照) · [任务边界](tasks.md#独立原型补充任务)
