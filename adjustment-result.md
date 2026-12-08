> **旧版人工导入调整记录** · 本文的 CHG-01、CHG-02 和验证结论适用于旧版四页原型。新版见[当前原型交接](prototype-manifest.md#当前版本)。

# 人工导入原型调整结果

**DONE_WITH_CONCERNS** `[已确认]` `CHG-01` 和 `CHG-02` 已实施，均通过核心浏览器验证并记为 `Completed`。隔离沙箱的网关就绪探针返回 `503`，实际 HTTPS 登录、授权复核和注销分别通过 `200`、`200`、`204` 验证。

## 1. 调整快照

`[已确认]` 2026-12-04（Asia/Shanghai），模式为 `执行修改`，基线为 `main@b5386fe`。报告内容 `COMPLETE`，文件写入 `WRITTEN`。用户在后续确认中选择「1」，授权将已确认的草案保存至 `/home/neil/Projects/forcast_system/adjustment-result.md`。授权范围为该报告文件。

## 2. 目标 CHG 与批准证据

`[已确认]` 用户回复 “Please implement the plan.”，批准了已列明的 `CHG-01` 文件区和批次概要提示、`CHG-02` 同页详情焦点调整。此前反馈报告的 `WRITTEN` 状态对应报告保存授权。 [候选范围与历史批准记录](prototype-feedback.md#7-候选-chg)

## 3. 影响分析

| CHG | 直接影响 | 相邻回归 |
|---|---|---|
| `CHG-01` | [已确认] `SCR-02/03 · FLOW-02/03 · STATE-03/04/07–09/11–13/16/18 · PD-05/07/09 · AC-02/18–23` | `FLOW-01/04`、`STATE-01/02/05/06/10/14/15/17`，覆盖越权、另一文件跳过、冲突及结果回链。 |
| `CHG-02` | [已确认] `SCR-04 · FLOW-04 · STATE-14/15 · PD-04 · AC-02/24`，`AC-24` 限展示侧。 | `SCR-03 / STATE-13`，覆盖从批次进入、查询、出处折叠和返回来源批次。 |

## 4. 修改文件

`[观察]` 仅修改原型 `index.html`，共增加 22 行、删除 2 行。该文件在开工前已处于未跟踪状态。清理后，既有跟踪差异和暂存区指纹均与基线一致。 [原型源码](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:858)

## 5. 前后对比

- **`CHG-01`** `[观察]` 原先需从按钮、状态和反馈中分别判断进度。现在文件区和批次概要集中显示当前步骤及下一步，退回时指向现有恢复按钮。待核验仍可尝试提交，原批复用明确显示原结果。 [修改前批次概要](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/before-batch-1440x900.png) · [修改后批次概要](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-batch-1440x900.png)
- **`CHG-02`** `[观察]` 修改前，四个视口展开详情后焦点都落在 `BODY`。详情标题加入 `tabindex="-1"` 后，展开即聚焦标题，收起回到同一记录的按钮。 [修改前浏览器记录](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/baseline-browser.json) · [窄屏焦点截图](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-detail-320x640.png)

## 6. SCR、FLOW、STATE、PD、AC 追踪

- `[已确认]` `FB-07 → CHG-01 → SCR-02/03 → FLOW-02/03`。步骤提示由现有状态推导，恢复沿用现有动作，以 `BV-02–08/11–14` 取证。 [批次步骤实现](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:911)
- `[已确认]` `FB-08 / BV-14 → CHG-02 → SCR-04 → FLOW-04`。焦点验收依据 `PD-04`，以 `BV-02/09` 回归未知值、获准字段和出处。`FIND-*` 为 `N/A`，反馈报告无对应评估编号。 [详情标题实现](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:964) · [反馈追踪](prototype-feedback.md#4-追踪矩阵)

## 7. 验证与回归

`[观察]` 内嵌 JavaScript 的 `node --check`、隔离 Compose 的 `config --quiet`、文件空白检查及 HTTPS 响应与源码逐字节比对均通过。正式 Vue 构建为 `N/A`，独立 HTML 原型无需经过该构建。

`[观察]` Excel 和 CSV **各通过 12 组浏览器检查**。`AC-22` 实测待核验时可提交，退回定位第 3 行招聘人数，新增与更新均为零，重新预览并补齐核验后可提交。原批重提保持同一批号，过期预览保留已生效人数 `9`，授权复核失败后可显式重试。两类越权账号的五类操作均被拒绝，页面未披露受限记录。 [双格式验证记录](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-browser-business.json) · [越权回归](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-browser-authorization.json)

## 8. 浏览器证据

`[观察]` Chromium `153.0.8010.12` 经 `https://localhost:8443/prototype/manual-import/index.html#login` 验证 `1440×900`、`768×1024`、`390×844`、`320×640`。每个视口用 Enter 和 Space 分别打开两条记录，确认标题处于可视区、Tab 顺序正确、Escape 收起出处并回焦、收起详情返回原记录按钮。四个视口的导入及退回恢复检查均通过。 [四视口记录](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-browser-responsive.json) · [320×640 恢复截图](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/after-recovery-320x640.png) · [键盘录屏](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/keyboard-focus-320x640.mp4)

## 9. Mock 与验证边界

`[已确认]` 沙箱使用现有本机镜像、JAR、localhost 证书和合成账号。会话走真实同源接口，导入校验、提交和出处使用原型的合成数据与内存状态。`STATE-18` 仅在隔离浏览器阻断该次复核。`AC-24` 取证覆盖页面、DOM 和无障碍树，正式留存由系统验收覆盖。 [原型模拟边界](prototype-manifest.md#mock--模拟--外部依赖替代)

## 10. CHG 最终状态

| CHG | 结果 | 完成依据 |
|---|---|---|
| `CHG-01` | `Completed` | [已确认] 双格式核心分支、恢复路径和四视口回归通过。 |
| `CHG-02` | `Completed` | [已确认] 四视口键盘焦点、来源批次回链和字段展示回归通过。 |

## 11. 未完成项

`[观察]` 网关就绪探针在仅启动会话链路的沙箱返回 `503`。全部核心浏览器检查已完成。

## 12. 文档同步检查

`[已确认]` `spec.md`、权威 `plan.md`、原型计划和 manifest 无需同步。`prototype-feedback.md` 保留历史反馈与批准记录，本轮无回写。

## 13. 运行生命周期与清理

`[观察]` 沙箱从 3 个合成账号、0 条撤销记录开始。初始化 Nacos 配置后账号链路恢复，临时静态根补齐默认页后浏览器图标请求恢复。登录前、有效会话中及退出后，站点存储均为空。重置后重新登录可见空批次。浏览器上下文已关闭，故障阻断已解除，本轮容器、网络、数据库卷及临时目录已移除，`127.0.0.1:8443` 已验证可重新绑定。此前的沙箱资源保持原有状态。 [存储与重置证据](/home/neil/.codex/visualizations/2026/12/04/01a24016-a77a-7572-89af-dddb4bb5d3db/storage-and-reset.json)

## 14. 下一阶段

`[已确认]` 两项可进入原型评估。交接物为已修改的 [人工导入原型](/home/neil/Projects/forcast_system/prototype/manual-import/index.html)、浏览器证据及本报告。
