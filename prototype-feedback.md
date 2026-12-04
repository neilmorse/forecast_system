# `prototype-feedback.md` · 人工导入原型

## 1. 反馈归纳快照

| 项目 | 记录 |
|---|---|
| 模式与目标 | [已确认] `执行修改`，本阶段只读。目标为 `/home/neil/Projects/forcast_system/prototype-feedback.md`。写入状态为 `WRITTEN`。 |
| 轮次与来源 | [已确认] 2026-12-04（Asia/Shanghai）展示后审阅。用户提供 7 张静态参考图，AI 审阅员依据图片、原型源码及展示证据补充 8 条反馈。15:23–15:32 的现场反馈仍为 0 条。 [展示快照](/home/neil/Projects/forcast_system/showcase-report.md:5) · [现场反馈记录](/home/neil/Projects/forcast_system/showcase-report.md:63) |
| 对照版本 | [已确认] `main@b5386fe`，含既有工作树改动。原型 HTML 的 SHA-256 仍以 `e0313b50d4d0` 开头，与原型创建阶段的浏览器记录一致。 [原型源码](/home/neil/Projects/forcast_system/prototype/manual-import/index.html) · [浏览器记录](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/browser-evidence.json) |
| 追踪范围 | [已确认] 当期人工导入 `SCN-01 / REQ-01、02`，覆盖 `SCR-01–04`、`FLOW-01–04`、`STATE-01–18`、`AC-02` 及 `AC-18–26`。 [原型简报](/home/neil/Projects/forcast_system/prototype-brief.md:81) · [原型计划](/home/neil/Projects/forcast_system/prototype-plan.md:109) |
| 依据与证据边界 | [观察] 本轮完成静态图像对照、源码与 SDD 核对，引用已有浏览器实测。参考图的交互、移动端表现、键盘和对比度未实测。`AC-24` 的原型证据限于展示侧。未发现本项目的 `FIND-*` 或既有反馈报告。 [治理规则](/home/neil/Projects/forcast_system/.codex/rules/constitution.md) · [执行协议](/home/neil/Projects/forcast_system/AGENTS.md) · [规格](/home/neil/Projects/forcast_system/spec.md:58) · [权威计划](/home/neil/Projects/forcast_system/plan.md:187) · [原型交接](/home/neil/Projects/forcast_system/prototype-manifest.md:71) |

## 2. 原始反馈

下表引号内是 **AI 审阅员在本轮形成的原话**。每条保留对应图片或展示证据。图片里的功能名称、数字和按钮用于说明画面内容，用户本轮的指令是对照审阅并补充反馈。

| 原始记录 | 来源与操作上下文 | AI 审阅原话 |
|---|---|---|
| 1 | 图 1 · 首次登录。静态图有品牌区、账号密码表单、记住与找回入口。 | 「当前登录页和参考图都把账号密码表单放在独立区域。当前原型更直接地交代了授权数据分析员的任务，建议继续突出登录和获准范围。参考图表单的小字和浅色提示需要在实际尺寸下核对可读性。记住登录和找回密码要先定义各自的行为。」 [图 1](/tmp/codex-clipboard-ea85861e-cb3c-49d3-86bb-33f19d3e884c.png) · [当前登录页](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:817) |
| 2 | 图 2 · 从筛选条阅读看板总览、趋势和排行。 | 「把已应用的筛选条件放在结果附近，能帮助读者判断数字属于哪个范围。页首是 2026 Q3，趋势轴延伸到 11 月。每个模块应写明自己使用的期间和单位，尤其要区分招聘发布条数与已知需求人数。」 [图 2](/tmp/codex-clipboard-f502fd87-88b8-4d8c-a822-2f18d73bce73.png) |
| 3 | 图 3 · 看板下半屏，从区域对比、预警和重点岗位明细看到覆盖质量及最近导入任务。 | 「把最近导入任务和数据质量放在分析结果附近，给了读者回查的线索。当前原型已经能从招聘发布详情回到来源批次，这条路径值得保留。覆盖率、质量分和紧缺指数需要明确怎么算，以及能追到什么证据。」 [图 3](/tmp/codex-clipboard-e3cfb5d7-1382-4989-b8e2-30a4adc120e8.png) · [当前出处及来源批次](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/BV-02-xlsx-source.png) |
| 4 | 图 4 · 查看账号、角色分布和权限矩阵。 | 「把角色、数据范围和操作权限并排展示，方便管理员核对授权。图中四类角色包含合并的运营与管理员角色，分工与现行规格有差异。涉及导入时，应能判断操作者是否具备数据分析员权限、当前范围是否获准。」 [图 4](/tmp/codex-clipboard-98ff2c2b-85a9-4bde-b313-3adab1394771.png) |
| 5 | 图 5 · 从岗位与技能分析页核对城市条数、占比和总量。 | 「六个城市的占比合计 114.1%，条数合计 146,800，页面总量是 128,640。需要说明同一招聘发布能否计入多个城市，以及各百分比用了什么分母。需求量和薪资双轴也应标清单位。」 [图 5](/tmp/codex-clipboard-c1f67a0c-717b-4c5e-b1a7-f64a11ac7e90.png) |
| 6 | 图 6 · 从专业调整建议进入依据和评审进度。 | 「建议旁边有『查看依据』，读者可以先核对来源。『采纳建议』需要说明点击后是选择待审建议、生成草稿，还是推进审批。多级评审、专业方向调整和模型置信度各自需要明确规则。」 [图 6](/tmp/codex-clipboard-1c5c983d-91de-493e-9b97-e6847adba24b.png) |
| 7 | 图 7 · 上传后查看步骤、待处理项及批次状态。 | 「步骤条和待确认提示让我容易找到当前任务。人工导入原型可以用同样的层级，把选文件、校验、预览、核验、提交和结果串起来，在退回处直接写明怎么恢复。图里的 JSON、字段映射、必填项和自动分析需要单独评审。」 [图 7](/tmp/codex-clipboard-908a8534-c3f8-408a-9874-4a84887dd3e6.png) · [当前文件选择](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/BV-01-file-required.png) · [当前未核验退回](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/BV-07-xlsx-reject.png) |
| 8 | 展示后补审 · 键盘打开招聘发布详情，依据本项目 `BV-14` 的已有实测和当前源码。 | 「键盘打开招聘发布详情后，详情出现，但标题没有获得焦点。建议展开后将焦点送到这条记录的详情标题，收起详情后回到同一行的『查看字段与出处』。」 [四视口展示记录](/home/neil/Projects/forcast_system/showcase-report.md:48) · [展开与收起逻辑](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:1083) |

## 3. FB 清单与分类

| FB | 原始记录 | 主分类与关系 | 归纳判断与处理方向 |
|---|---:|---|---|
| `FB-01` | 1 | 偏好 | [观察] 双区登录已有对应布局。[待确认] 记住与找回涉及新增认证行为。视觉可读性留作审阅意见。 |
| `FB-02` | 2 | 偏好，与 `FB-05` 共享统计口径主题 | [推断] 结果旁的筛选摘要有参考价值。Q3 总览与滚动趋势可采用不同窗口，模块应标明各自期间。 |
| `FB-03` | 3 | 观察，与 `FB-02` 为同页互补 | [观察] 当前已有来源批次回链。[待确认] 参考图中的质量评分、覆盖率及指数计算需要业务定义。 |
| `FB-04` | 4 | 需求变更，角色与范围冲突 | [冲突] 参考图的角色分工和导入权限矩阵与现行职责对应不清。实际授权沿用规格，差异交 SDD 评审。 |
| `FB-05` | 5 | 缺陷候选，与 `FB-02` 共享统计口径主题 | [观察] 图示数字可复算。[待确认] 若分组可重叠，应标明归属和分母。若属于互斥分组，应核算样例。结论限于参考图。 |
| `FB-06` | 6 | 需求变更，审批范围待决 | [观察] 图示有采纳和多级评审入口。[待确认] 操作语义、层级和正式生效条件需要产品裁决。 |
| `FB-07` | 7 | 偏好，关联需求变更与技术约束 | [推断] 现有状态足以呈现进度和恢复动作。[冲突] 图示格式、必填项和自动处理超出或不同于现行人工导入契约。步骤提示可独立形成候选。 |
| `FB-08` | 8 | 缺陷候选，展示预期与实测冲突 | [观察] 四视口打开详情时，标题未获得焦点。[推断] 源码已调用标题的 `.focus()`，标题未设 `tabindex`，修正范围可以限定在同页详情展开。 |

## 4. 追踪矩阵

`FIND` 全部为 `N/A`，目前没有对应编号的评估产物。`BV-*` 为原型浏览器验证编号。下表中的后续 AC 仅用于 SDD 回馈。

| FB | SCR / FLOW / STATE | AC / PD | 证据与边界 |
|---|---|---|---|
| `FB-01` | `SCR-01 / FLOW-01 / STATE-01、02` | `AC-25 / PD-04、07、08` | [已确认] 现有登录、角色与范围校验有直接映射。记住与找回暂无现行映射。 [登录计划](/home/neil/Projects/forcast_system/prototype-plan.md:99) |
| `FB-02` | `N/A`，当期无统计看板 | 后续 `AC-04、12`，`PD N/A` | [已确认] 统计属于 `SCN-02 / REQ-04`，窗口和维度适用 `O-02`。 [统计规格](/home/neil/Projects/forcast_system/spec.md:132) |
| `FB-03` | 回查部分 `SCR-03/04 / FLOW-04 / STATE-13–15` | `AC-02、24 / PD-05、07` | [已确认] 已有获准结果和出处回查。质量评分与统计预警缺当期映射。 [结果流程](/home/neil/Projects/forcast_system/prototype-plan.md:139) |
| `FB-04` | 当期拒绝分支 `SCR-01–04 / FLOW-01–04 / STATE-02`；管理页 `N/A` | `AC-25 / PD-07、08`；审计另见后续 `AC-10` | [冲突] 以规格角色职责和现行逐操作授权为依据。 [角色规格](/home/neil/Projects/forcast_system/spec.md:48) · [授权回归](/home/neil/Projects/forcast_system/prototype-plan.md:275) |
| `FB-05` | `N/A`，当期无岗位统计页 | 后续 `AC-04、12 / PD N/A` | [已确认] 可追到发布条数与去重口径。[待确认] 城市归属和薪资分析口径。 [统计规格](/home/neil/Projects/forcast_system/spec.md:132) |
| `FB-06` | `N/A`，当期无专业调整或课程审批页 | 课程子集参考后续 `AC-06–09、16 / PD N/A` | [已确认] 课程草稿、证据和审批有后续规格。专业方向调整待定。 [范围与审批边界](/home/neil/Projects/forcast_system/spec.md:156) |
| `FB-07` | `SCR-02/03 / FLOW-02/03 / STATE-03、04、07、08、09、11–13、16、18` | `REQ-02 / AC-02、18–23 / PD-05、07` | [已确认] 可复用现有步骤、结果和恢复路径。新增格式、映射、必填规则及自动分析进入 SDD。 [流程与状态](/home/neil/Projects/forcast_system/prototype-plan.md:129) · [模板契约](/home/neil/Projects/forcast_system/spec.md:99) |
| `FB-08` | `SCR-04 / FLOW-04 / STATE-14、15` | `PD-04 / BV-14`；`AC-02、24` 为详情场景及回归依据 | [观察] 焦点断言来自展示记录和可访问性基线。 [展示实测](/home/neil/Projects/forcast_system/showcase-report.md:48) · [键盘基线](/home/neil/Projects/forcast_system/prototype-plan.md:224) |

## 5. 重复关系

[观察] 未发现可判为重复的独立反馈。`FB-02` 与 `FB-03` 分别记录同一看板上下半屏。`FB-05` 来自单独的分析页，与 `FB-02` 共享统计口径主题，并新增了可复算的城市样例。三条分别保留。

## 6. 冲突关系

| 关系 | 双方证据与裁决 |
|---|---|
| `FB-04` · 授权角色 | [冲突] 图 4 展示四类角色及导入权限矩阵。规格单列数据分析员负责授权范围内的导入，并区分系统管理、审计和专业审批职责。若拟采用参考角色，需先由业务权限负责人明确角色映射和数据范围。 [现行角色](/home/neil/Projects/forcast_system/spec.md:48) |
| `FB-05` · 城市统计 | [待确认] 六城合计超过页面总量，可能来自允许重复归属，也可能来自样例口径错误。由统计业务负责人明确城市归属和分母后再裁决。 [分析图](/tmp/codex-clipboard-c1f67a0c-717b-4c5e-b1a7-f64a11ac7e90.png) |
| `FB-07` · 导入契约 | [冲突] 图 7 列出 JSON，并把技能要求、发布日期等列为必填。现行契约为 `.xlsx` 和 UTF-8 CSV，技能要求与原始发布日期选填，来源渠道、取得时间及可追溯出处有明确要求。步骤提示可按现行流程独立调整。 [导入契约](/home/neil/Projects/forcast_system/spec.md:99) |
| `FB-08` · 详情焦点 | [冲突] `BV-14` 展示脚本预期标题获得焦点，四视口实测均未达到。原 `PD-04` 批准人可裁决同页详情的具体焦点落点。 [展示结果](/home/neil/Projects/forcast_system/showcase-report.md:48) · [可访问性基线](/home/neil/Projects/forcast_system/prototype-plan.md:224) |

## 7. 候选 CHG

两项候选的文件范围均为 [人工导入原型 HTML](/home/neil/Projects/forcast_system/prototype/manual-import/index.html)。

| CHG | 状态与来源 | 影响与建议 | 风险与验证 | SDD 与批准 |
|---|---|---|---|---|
| `CHG-01` | `Proposed` · `FB-07` | [推断] 在 `SCR-02/03` 的文件区和批次概要中，用现有状态显示当前步骤、下一步及退回恢复入口。覆盖 `FLOW-02/03`，关联 `PD-07`。 | 原批复用容易被误读成新批已生效，待核验也可能被误读为禁止提交。用 Excel 和 CSV 核对正常导入、可继续提示、原批复用、模板退回、未核验退回、过期重预览及授权复核失败。`AC-22` 仍能尝试提交并验证整批零生效。 | 仅调整现有状态的呈现，规格与接口无需回写。所需批准者为原 `PD-07` 的导航与批次交互批准人。 |
| `CHG-02` | `Proposed` · `FB-08 / BV-14` | [观察] 使 `SCR-04 / FLOW-04 / STATE-14、15` 的同页详情标题可由程序聚焦，展开后聚焦标题，收起后回到原记录按钮。关联 `PD-04`。 | 检查焦点顺序和窄屏滚动位置。在原四视口用键盘验证打开、继续 Tab、收起并回焦。核对从批次进入、查看出处与返回批次，确认授权展示及未知值符合 `AC-02、24` 的原型场景。 | 仅调整可访问性行为，规格与接口无需回写。所需批准者为原 `PD-04` 的可访问性基线批准人。 |

[原型决策及批准角色](/home/neil/Projects/forcast_system/prototype-plan.md:239) · [未核验与键盘验证](/home/neil/Projects/forcast_system/prototype-plan.md:272)

## 8. SDD 回馈

| 来源 | 待裁决及重新映射入口 |
|---|---|
| `FB-01、04` | [待确认] 登录记忆、找回密码、角色合并、数据范围和管理权限。若采纳，先评审 `spec.md` 的角色及 `REQ-01/03`，再评审 `plan.md` 的会话与授权契约，重新映射登录和管理流程。 [角色规格](/home/neil/Projects/forcast_system/spec.md:48) · [会话契约](/home/neil/Projects/forcast_system/plan.md:187) |
| `FB-02、03、05` | [待确认] 看板和分析页的统计单位、期间、城市归属、分母、覆盖率、质量分、技能热度和导出范围。进入 `SCN-02 / REQ-04 / O-02` 评审，需新增指标或接口时先更新对应规格与计划。 [统计规格](/home/neil/Projects/forcast_system/spec.md:132) · [维度待确认项](/home/neil/Projects/forcast_system/spec.md:235) |
| `FB-06` | [待确认] 区分已规划的课程草稿审批与待定的专业方向调整。若采纳多级评审，先定义采纳、提交、退回和正式生效，再评审 `REQ-06/07` 及相应验收标准。 [范围边界](/home/neil/Projects/forcast_system/spec.md:58) · [课程审批契约](/home/neil/Projects/forcast_system/spec.md:156) |
| `FB-07` | [冲突] 如需 JSON、可配置字段映射、调整必填字段或自动分析，分别评审 `REQ-02` 模板与批次契约、`REQ-05` 的 AI 用途与复核条件，以及 `plan.md` 的解析和接口。文档评审后重新映射，方可提出相应候选。 [模板契约](/home/neil/Projects/forcast_system/spec.md:99) · [AI 抽取规则](/home/neil/Projects/forcast_system/spec.md:144) · [导入接口](/home/neil/Projects/forcast_system/plan.md:208) |

## 9. 批准请求

- `CHG-01` 待原 `PD-07` 批准人确认现有导入与批次状态的提示范围及验收方式。
- `CHG-02` 待原 `PD-04` 批准人确认同页详情的展开与收起焦点行为。
- [已确认] 2026-12-04，用户回复「确认并写入」，授权保存本版报告。两项候选仍为 `Proposed`。

## 10. 阻塞与验证

[已确认] 已逐图核对来源、现行规格、原型源码及已有展示证据，复算图 5 的条数和占比，复核原型文件与上游报告指纹。本轮未重跑浏览器。参考图中的动态行为、可访问性及指标算法仍待验证。

[待确认] 扩围事项停在 SDD 评审，影响范围见第 8 节。现有证据足以审阅两项原型候选。七张参考图目前通过本轮聊天附件及 `/tmp` 路径追溯，归档后的长期可访问性尚未确认。

## 11. 下一阶段入口

仅将取得具体批准证据的 `Approved CHG-*` 交给原型调整阶段。当前可交接实施的项数为 **0**。
