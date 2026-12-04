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

[观察] CSS 和脚本内联于单文件。原型与本批验证使用相同的四个目标视口 `1440×900`、`768×1024`、`390×844`、`320×640`。 [原型交接](prototype-manifest.md) · [状态与调整证据](adjustment-result.md)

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

- [已确认] 本批隔离视图使用真实接口。登记样本、模拟并发和合成发布仍作为原型及测试证据。迁移单测中的响应替身与真实浏览器证据分别记录。 [原型 Mock 边界](prototype-manifest.md)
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
