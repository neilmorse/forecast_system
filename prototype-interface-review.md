# 新版原型与已实现接口核对

待评审 · 2026-12-04。核对对象为 `prototype/index.html`、正式 Vue 应用的两套人工导入页面，以及网关对外开放的业务接口。当前里程碑要求分析员在授权范围内上传、核验、整批提交和回查。新版原型约定使用离线合成数据。[规格范围](spec.md#L58) · [业务接口契约](plan.md#L202)

## 正式前端尚未接入的接口

网关和控制器共提供 11 项公开业务操作，按 HTTP 方法和路径计数。正式 Vue 应用能找到其中 10 项的服务调用。另有服务间授权检查，由后端调用。[网关公开路由](backend/gateway-service/src/main/java/com/yt/gateway/config/PublicRoutes.java#L56) · [服务间授权](backend/user-service/src/main/java/com/yt/user/controller/AuthorizationController.java#L29)

| 公开业务操作 | 正式前端 | 新版离线原型 |
| --- | --- | --- |
| 会话登录、查询、注销（3 项） | 已调用，处理令牌及获准范围 | 演示登录、恢复会话、退出与切换角色。[会话服务](frontend/src/services/session.ts#L16) · [演示会话](prototype/talent-app.js#L46) |
| 上传文件、查询批次列表、详情及分页行（4 项） | 已调用，两种文件格式共用流程 | 可选 A–G 样例、查看批次及部分明细。[导入服务](frontend/src/services/imports.ts#L71) · [样例选择](prototype/talent-workflows.js#L129) |
| 替换逐字段核验集合（1 项） | **缺少 PUT 调用及保存、撤回操作** | 能填依据并随整批提交，没有独立保存核验集合、回读核验人及时间的步骤。[核验接口](backend/data-service/src/main/java/com/yt/data/controller/ConfirmationController.java#L38) · [原型核验](prototype/talent-workflows.js#L173) |
| 整批提交（1 项） | 已调用，传当前 revision，仅 READY 可提交 | 本地可提交或整批退回。[正式提交](frontend/src/pages/ImportBatchPage.vue#L35) · [本地提交](prototype/talent-data.js#L331) |
| 查询招聘发布分页列表及详情（2 项） | 已调用，可展示获准字段及多个出处 | 可从批次或岗位打开记录，缺少完整发布分页入口。[发布服务](frontend/src/services/publications.ts#L18) · [发布详情](prototype/talent-insights.js#L553) |

**直接影响**：上传含已有发布变更的文件，后端会生成 `REVIEW_REQUIRED` 批次。两套正式页面都只允许 `READY` 提交。分析员在页面上无法保存部分核验、补齐或撤回依据，也无法让该批次进入待提交状态。规格 AC-21 的正式页面链路在此中断，AC-22 的未核验提交退回也无法从该状态触发。任务表已登记 T082–T088。[另一套批次页](frontend/src/pages/manual-import/BatchPage.vue#L32) · [任务清单](tasks.md#L660)

## 已有接口能力与原型演示的差异

| 操作 | 核对结果与影响 |
| --- | --- |
| 文件输入与样例下载 | 正式应用可上传统一模板 XLSX 和 UTF-8 CSV。新版只选择内置来源样例。“下载示例 CSV”导出来源原表头和原值，表单中填写的来源、取得时间、出处也未随文件导出。Chrome 实际下载的 E 样例交给后端表头校验器后，第 1 行第 1 列“公司名称”被判为未知模板字段。用正式验收 CSV 作对照，17 个表头均通过。另一个转换差异是原型取得时间使用本地日期时间，而正式模板要求带时区偏移。[下载实现](prototype/talent-workflows.js#L392) · [正式模板](backend/data-service/src/main/java/com/yt/data/parse/ImportTemplate.java#L14) · [时间校验](backend/data-service/src/main/java/com/yt/data/service/ImportRowValidator.java#L77) |
| 发布识别与疑似重复 | 正式接口用来源内发布编号、原始链接判断同次发布，对缺少可靠标识、同名疑似重复分别给出可继续的提示。原型用预设记录 ID 与已有记录比对，预览只有新增、更新、跳过、错误四类结果。内置的“已有发布内容一致”样例只能验证跳过。[正式识别](backend/data-service/src/main/java/com/yt/data/service/PublicationMatcher.java#L23) · [原型比对](prototype/talent-data.js#L275) |
| 同批冲突与过期预览 | 本次直接对原型数据模型做了两项复核。① 给同一新发布设置两行、人数分别为 3 和 5，结果为“已完成”，记录数增加 2。② 预览一条薪资更新后让另一批先更新同一薪资，再提交原依据，旧预览仍成功覆盖了后来生效的值。依 AC-26、AC-23，两种情况都应整批退回。这两项输入由模型复核构造，标准 E 样例不包含这些情形。[原型预览与提交](prototype/talent-data.js#L331) · [后端冲突用例](backend/data-service/src/test/java/com/yt/data/service/PublicationConflictTest.java) · [后端过期处理](backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java#L127) · [验收标准](spec.md#L183) |
| 幂等与批次状态 | 正式服务对同一授权范围内已成功的相同文件在上传时就返回原结果，预览成功也有批次 ID 和修订号。原型到提交时才生成批次或按样例内容找回成功批次，无法演示从批次列表恢复一个尚待核验的服务端批次。[正式上传回执](backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java#L50) · [原型批次生成](prototype/talent-data.js#L331) |
| 分页与溯源 | 正式接口支持按授权范围浏览全部批次行、招聘发布和获准出处。原型中的基线批次只列前 8 条，岗位对话框只列最近 5 条，记录显示一组来源。反向也有差异：原型可从招聘发布精准回到来源批次，正式发布 DTO 只含 id、fields、sources，来源条目没有 batchId，直接打开发布详情时无法由响应确定批次。[批次页面](prototype/talent-workflows.js#L210) · [岗位证据](prototype/talent-insights.js#L608) · [正式发布字段](frontend/src/api/types/publications.ts#L8) |
| 账号范围与来源授权 | 正式系统按账号、数据范围和来源授权过滤可读字段及记录，并处理过期、撤权及拒绝请求。原型按角色切页、按教师身份减少详情字段；不同学校或来源范围、单条记录只许汇总、会话过期后的返回流程都无法按正式规则演示。[正式路由守卫](frontend/src/router/index.ts#L62) · [后端可见字段](backend/data-service/src/main/java/com/yt/data/service/ImportBatchVisibility.java#L98) · [原型角色](prototype/talent-app.js#L14) · [原型证据](prototype/talent-insights.js#L553) |

## 七个业务模块的服务覆盖

数据导入模块已有正式的上传、核验、提交及查询接口。产业看板、岗位与技能分析可以利用招聘发布明细，但当前网关没有专用聚合统计接口。专业调整建议、课程与技能点审批、报告与成果、系统管理里的账号授权维护和审计日志查询，当前也没有相应公开业务 API。现有内部授权检查只回答某次访问是否获准。规格将统计、课程流转、完整账号管理与审计列入后续里程碑，专业调整建议和独立报告编制的交付阶段待确认。[公开路由](backend/gateway-service/src/main/java/com/yt/gateway/config/PublicRoutes.java#L56) · [范围边界](spec.md#L66)

## 补查：管理员模型配置与全员 AI 分析

| 功能 | 独立原型 | 正式系统 |
| --- | --- | --- |
| 系统管理员配置 AI 模型 | 系统管理第四个页签已按墨刀恢复为「AI 大模型配置」。管理员可修改两个演示配置的模型名称、标识和输出详略，并选择当前模型。运行时对模型配置取快照，历史结果继续显示当时的模型。[墨刀管理页截图](/home/neil/.codex/visualizations/2026/12/04/01a2403f-3328-7630-a881-c0971b2c675a/ref-admin.jpg) · [配置实现](prototype/talent-ai-view.js#L3) | 正式 Vue 应用与公开 API 仍缺少模型维护、启用接口。生产模型清单及维护权限见 [O-03](spec.md#L237)。 |
| 五角色发起 AI 分析和回查结果 | 顶栏提供「AI 分析」。专业负责人可选六城区域汇总，教师可选本校生效课程，数据分析员可选获准来源，系统管理员可选模型配置，审计员可选日志角色。结果和历史按当前角色展示。招聘分析使用本次演示授权的 A、E 来源，输入及输出均在当前页面会话中处理。[角色分析](prototype/talent-ai.js) · [浏览器验收](prototype/tests/ai-browser.cjs) | 正式前后端仍缺少分析调用与模型推理接口。岗位文本抽取与课程辅助生成另见 [REQ-05](spec.md#L154) 和 [REQ-07](spec.md#L167)。 |

## 验证范围

本次复跑正式前端 Vitest，11 个文件共 141 项通过；独立原型 Node 测试 5 项通过。另用离线 Chrome 下载 E 文件、运行后端表头校验器，并直接调用原型模型核对两类冲突。后端接口覆盖依据本次检查的网关、控制器、服务实现和仓库用例。本次未启动后端或重跑数据库端到端验收。[原型测试](prototype/tests/) · [正式前端服务](frontend/src/services/) · [待执行的端到端任务](tasks.md#L857)
