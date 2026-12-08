# 产业人才智库原型交接

## 当前版本

演示基线为提交 `2ca239d` 的产业人才智库高保真原型。2026-12-05 按实现补记。旧版人工导入的运行说明和编号见[人工导入历史版本](#人工导入历史版本)。

**打开方式**　保留整个 `prototype/` 目录，用浏览器直接打开 [prototype/index.html](prototype/index.html)。账号与密码均为 `demo`，登录后默认进入专业负责人看板。顶栏可切换五种角色、发起 AI 分析。刷新可恢复当前标签页的演示会话，顶栏「会话与重新开始」可重置样例、课程、模型和结果。

| 入口 | 适用范围 | 数据与服务 |
| --- | --- | --- |
| [新版独立原型](prototype/index.html) | 登录和七个业务模块，供产品演示与交互验收 | 全部使用本地合成数据，包括模拟登录、导入、审批和 AI 分析。浏览器直开，无需启动服务。 |
| [旧版人工导入原型](prototype/manual-import/index.html) | 复查旧版试用反馈、评审和迁移依据 | 原展示环境经 HTTPS 调用真实会话接口。导入、核验及发布数据使用登记样例模拟。 |
| [正式 Vue 应用](frontend/src/router/index.ts) | 登录、人工导入与招聘发布查询 | `/scopes/:scopeId/imports` 与 `/prototype/manual-import/scopes/:scopeId/imports` 均为正式 Vue 路由，调用同源网关。 |

## 功能接入与验收

| 状态 | 在该版本中可核实的功能 |
| --- | --- |
| 正式前端已接入 | 会话登录、查询、注销，统一模板 Excel/CSV 上传，批次列表、详情、行分页，待提交批次整批提交，招聘发布分页与详情。共 10 项公开业务操作。 |
| 后端已实现，正式前端待接入 | 第 11 项为逐字段核验。两套 Vue 页面均无法保存或撤回核验依据，含更新的批次会停在「待核验」。[T082–T088](tasks.md#L660) |
| 仅原型演示 | A–G 样例映射、产业看板、岗位与技能分析、专业建议、课程审批、报告与成果、账号权限展示、日志查看、模型切换及五角色 AI 分析。 |
| 正式端到端已验证的范围 | 旧版迁移在隔离环境验证了登录、双格式新增、无效文件整批退回、发布回查与越权拒绝。完整更新核验和双会话回归仍待验收。[迁移验证与限制](prototype-migration-report.md#8-验证与回归) |

- 了解角色和页面，可查[原型简报](prototype-brief.md)与[流程设计](prototype-plan.md)。
- 检查演示结果或评估正式迁移，可查[新版浏览器验收](design-qa.md)与[功能及接口对照](prototype-interface-review.md)。
- 追溯旧版决策，可查[展示](showcase-report.md)、[反馈](prototype-feedback.md)、[调整](adjustment-result.md)与[迁移](prototype-migration-report.md)记录。

---

## 人工导入历史版本

以下记录适用于旧版四页原型，包括当时的 HTTPS 环境、批准记录和浏览器检查。

**人工导入原型交接**

## 创建快照

- [已确认] 执行修改，2026-12-04。进入创建裁决为 `READY_WITH_CONCERNS`，现行关键决策 `PD-01–05/07–09` 均有逐项批准。实施范围是 `SCN-01`、`REQ-01/02`、`AC-02 / AC-18–26`。历史 `PD-06` 为 `Rejected`，由 `PD-08/09` 替代。[原型计划](prototype-plan.md#8-pd-清单) · [需求规格](/home/neil/Projects/forcast_system/spec.md:169)
- [观察] 目标为 `/home/neil/Projects/forcast_system`，基线 `main@b5386fe`。技术形态为中保真独立 HTML/CSS/JavaScript 单文件，由现有 Nginx 提供 HTTPS 和会话转发。[项目宪法](/home/neil/Projects/forcast_system/.codex/rules/constitution.md:9) · [项目协议](/home/neil/Projects/forcast_system/AGENTS.md)

## 源码路径与运行说明

- [观察] 修改 [index.html](/home/neil/Projects/forcast_system/prototype/manual-import/index.html)，新增本清单。入口为 [HTTPS 登录工作台](https://localhost:8443/prototype/manual-import/index.html#login)，其余片段为 `#imports`、`#batch`、`#publications`。
- [已确认] 运行前提为获准的隔离 Compose 项目、已迁移的用户库、现有账号和网关 JAR、本机容器镜像、localhost 证书和三类合成验收账号。使用验收人员提供的密码手动登录。本轮使用 Chromium `153.0.8010.12`、Docker Compose `5.8.1`、Node `24.22.3` 和已安装的 Playwright `1.65.1`。桌面 `1440×900`、平板 `768×1024`、移动 `390×844`、窄屏 `320×640` 均按 100% 缩放检查。
- [已确认] 当前隔离项目保持运行。复跑本轮入口只需发布更新的 HTML 并访问。以下启动命令供自有、已准备且未运行的隔离项目使用。

```bash
cd /home/neil/Projects/forcast_system
install -D -m 0644 prototype/manual-import/index.html frontend/dist/prototype/manual-import/index.html
HTTPS_PORT=8443 docker compose --env-file "$FORCAST_PROTOTYPE_ENV_FILE" \
  --project-name "$FORCAST_PROTOTYPE_COMPOSE_PROJECT" -f deploy/compose.yaml \
  up -d --pull never --no-build user-service gateway-service nginx
```

- [观察] 本轮复用 `forcast-prototype-bv-la3auhhe`，环境文件为 `/tmp/forcast-prototype-bv-la3auhhe/compose.env`，证书为该目录的 `localhost.crt`。使用受信的同一证书访问 localhost。Playwright 进程以该证书的公钥指纹限定证书例外。
- [已确认] 直接使用 [样本目录](/home/neil/Projects/forcast_system/tests/fixtures/imports) 中的 `valid`、`invalid-100`、`review-cases`、`privacy` 四对 Excel/CSV。其余核验用例从 `backend/data-service` 调用 `ImportCaseFiles.generate(ImportCaseFiles.load(), caseName, format)`，分别使用 `Format.XLSX` 和 `Format.CSV`。以返回的键写入 `用例名--文件键.扩展名`，所需文件名显示在文件选择框下方。模板错误样本从 `valid` 移去企业名称表头并保存为 `template-missing-company.xlsx` 和 `template-missing-company.csv`。生成器使用现有测试类、POI 和 Commons CSV，临时样本放在 HTTP 静态根目录之外。[样本生成实现](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/parse/ImportCaseFiles.java:44)

## 运行生命周期与清理

- [观察] 使用既有 Nginx `218181`、网关 `217970`、用户服务 `218071`，Nginx 占用 `127.0.0.1:8443`。本轮仅发布原型入口、启动隔离浏览器及本地样本生成进程。用户服务就绪探针返回 `200`，网关就绪探针返回 `503`，真实会话链路另行实测。
- [观察] 正常退出和「重置本案」发出 `DELETE /api/session`，响应 `204`。验收会话逐案注销，故障注入解除，Chromium 关闭。运行生成物为独立静态入口、临时的生成样本、浏览器断言与录屏帧。保留发布副本、脱敏截图、9 段录屏及浏览器记录，清理本轮临时目录。原有容器、卷、服务端数据、历史文件及日志按用户选择保留。端口仍由既有 Nginx 监听。
- [已确认] 仅在自有隔离项目结束时，使用同一 `docker compose --env-file "$FORCAST_PROTOTYPE_ENV_FILE" --project-name "$FORCAST_PROTOTYPE_COMPOSE_PROJECT" -f deploy/compose.yaml` 前缀执行 `stop nginx gateway-service user-service mysql nacos redis`，再用 `ss -ltn '( sport = :8443 )'` 确认释放。本轮复用的环境不执行停止命令。

## SCR 覆盖

| 标识 | 入口与源码 | 职责与验证 |
| --- | --- | --- |
| `SCR-01` | `#login`，`loginTemplate` | [观察] 手动输入、真实登录、授权范围、失败及退出。BV-01/10/15。 |
| `SCR-02` | `#imports`，`importsTemplate` | [观察] 格式和登记样本、校验等待、批次列表、重选。BV-02–05/07–08/11–12。 |
| `SCR-03` | `#batch`，`batchTemplate` | [观察] 行决定、逐字段核验、整批提交、退回与结果。BV-02–09/11–14。 |
| `SCR-04` | `#publications`，`publicationsTemplate` | [观察] 获准发布、实际值、未知值、来源与出处。BV-02/04–09/13–15。 |

## FLOW 覆盖

| 标识 | 浏览器步骤及结果 |
| --- | --- |
| `FLOW-01` | [观察] `#login → #imports`。错误密码被拒绝。范围甲分析员获准，同范围教师与范围乙分析员的五类尝试均被拒绝。已撤销会话回登录。BV-01/10/13/15。 |
| `FLOW-02` | [观察] `#imports → #batch`。两格式登记文件展示校验进度，进入预览、原批复用或文件级和行级退回。空选及错选均停在导入页。BV-01–05/11–12。 |
| `FLOW-03` | [观察] `#batch` 内核验、提交、取回结果。未核验与过期均退回，从导入页重选后进入新批次。提交时会话请求失败保持零生效，恢复后显式提交。BV-06–08/13–14。 |
| `FLOW-04` | [观察] 从批次列表或结果查询 `#publications`，展开获准记录和出处，从记录回批次。两格式的未知值、前后快照、依据与拒绝条件均已走查。BV-02/04–09/11/13–15。 |

## STATE 覆盖

| 标识 | 实测触发、观察和恢复 |
| --- | --- |
| `STATE-01/02` | [观察] 真实会话获准后可进入工作区和空列表。凭据错误、越权、撤销和退出后的受限访问触发拒绝或回登录。BV-01/10/15。 |
| `STATE-03/04/05/06` | [观察] 有效预览可提交。无可靠标识及同名异标识显示可继续提示。同发布另一文件显示跳过。BV-02/04–06。 |
| `STATE-07/08` | [观察] 待核验显示旧值、拟值、出处和依据。确认后可提交。同一成功文件返回原批号，记录仅生效一次。BV-04/06–08。 |
| `STATE-09/10/11/12` | [观察] 三条无效行、同批人数冲突、未核验和过期分别阻断。记录快照保持原样，过期案保留另一操作已生效的人数 `9`。重选生成新预览。BV-03/07/08/11。 |
| `STATE-13/14/15` | [观察] 成功后可追批次和出处，空人数与日期为「未知」。隐私样本的获准技能可见，超范围联系信息及不应出现在展示投影中的字段均未进入 DOM 和无障碍树。BV-02/06/09。 |
| `STATE-16/17/18` | [观察] 缺企业名称表头、双标识冲突和提交时权限复核失败均显示明确反馈。改用合规文件或恢复会话复核后可继续。BV-11–13。 |
| 补充状态 | [观察] 浏览器检查了登录等待、上传与提交加载、按钮禁用、空批次和空结果、焦点反馈及错误定位。BV-01/02/14/15。 |

## 应用的 Approved PD

| 决策与批准证据 | 实施位置及可观察结果 |
| --- | --- |
| [已确认] [PD-01/03](prototype-plan.md#8-pd-清单)，第一轮批准单文件及 HTTPS | `index.html` 和 Nginx 静态入口，四个片段复用同源会话。 |
| [已确认] [PD-02/04](prototype-plan.md#8-pd-清单)，第二轮批准中保真和四视口无障碍基线 | 四个视图保留既有视觉语言，文件与核验控件有标签，错误可聚焦，表头保留语义，窄屏重排。 |
| [已确认] [PD-05/07](prototype-plan.md#8-pd-清单)，第三轮批准样本、会话复核和批次交互 | 登记文件名、内存快照、逐字段确认、真实范围复核、退回后重选。 |
| [已确认] [PD-08](prototype-plan.md#8-pd-清单)，明确选择现有账号服务 | 手动提交凭据。服务端提供角色与范围。浏览器站点存储为空。 |
| [已确认] [PD-09](prototype-plan.md#8-pd-清单)，第三轮批准并确认替代历史方案 | 合成出处、过期变更、隔离浏览器阻断提交前复核。解除阻断后可显式再提交。 |

## Mock / 模拟 / 外部依赖替代

- [观察] UI 标识「模拟上传」「模拟提交」「合成来源」。上传仅匹配登记文件名。行决定、核验、批次状态、记录、出处及另一操作改人数均来自合成场景和浏览器内存。重置退出并恢复本案初态，刷新回默认案与登录。原文件重提验收留在同一会话。
- [观察] `POST/GET/DELETE /api/session` 走真实账号服务，业务动作复核服务器返回的授权范围及角色，再应用合成样本用途。故障注入仅在隔离浏览器阻断该次复核。

## 限制与非生产边界

- [已确认] 当前覆盖原型可观察行为。字节解析、业务服务逐操作授权、事务、真实并发与幂等、数据持久留存、生产身份接入、站外出处、性能及广泛浏览器兼容性由独立验收覆盖。AC-24 本轮证据限展示侧。

## 验证记录

- [观察] 修改前以 Chromium 在真实 HTTPS 和账号链路复现三项失败。静态页显示及代填验收密码，未选文件能生成预览，退回后直接新建批次。修正后的检查覆盖手动输入、样本必选及回导入页重新选择。
- [观察] Chromium 实测覆盖 `BV-01–15`、十项里程碑验收及四个视口，37 个场景全部通过。补验了登录等待、双格式结果逐项对比、浏览器前进与返回时的会话复核。键盘检查含粘贴、Tab、Enter、Space、Escape、文件选择、核验、错误定位、收起后恢复焦点。抽查普通文本与控件边界对比，查看表头及隐私投影的无障碍树。控制台与同源请求白名单通过，测试产生的无效凭据、会话过期和复核故障具有对应反馈。[脱敏浏览器记录](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/browser-evidence.json)
- [观察] `node --check` 校验提取的内嵌 JavaScript，`docker compose config --quiet` 校验隔离配置，`git diff --check` 通过。使用 `curl --cacert` 实测静态入口 `200` 且响应内容与源码完全一致，未认证的 `GET /api/session` 返回 `401`。正式 Vue 构建及类型检查对独立单文件为 `N/A`。依赖声明、锁文件、权威文档和既有跟踪改动与开工指纹一致。

## 未实现与未验证项

- [观察] 网关就绪探针仍返回 `503`。登录 `200`、当前会话复核 `200` 和注销 `204` 已通过真实浏览器验证。异常探针保留为环境关注项，覆盖范围限原型会话链路。
- [已确认] 本轮未消费历史 `PD-06`。账户管理、正式导入解析与持久化、真实来源和其余里程碑由各自阶段验收。

## 展示入口

1. [已确认] 在桌面打开 [登录工作台](https://localhost:8443/prototype/manual-import/index.html#login)，使用范围甲验收分析员，选择已获准范围。
2. [已确认] 选择 `valid.xlsx` 或 `valid.csv`，校验、预览、提交后从招聘发布查看来源和未知值。[结果截图](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/BV-02-xlsx-source.png)
3. [已确认] 切至未核验案展示整批退回并重选，或切至人数更新案展示旧预览退回和人数 `9` 的恢复起点。[未核验退回录屏](/home/neil/.codex/visualizations/2026/12/04/01a23fd0-ba41-7601-8bc2-d4b3625d2e53/BV-07-xlsx.mp4)
4. [已确认] 演示结束用「重置本案」退出并恢复内存数据。重登后可换 CSV 复验。
