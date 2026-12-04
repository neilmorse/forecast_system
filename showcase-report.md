**DONE_WITH_CONCERNS**。已在独立沙箱完成四条核心流程、18 个计划状态和四个视口的展示，共取得 41 项浏览器检查结果。招聘发布详情展开后，键盘焦点未移到详情标题。沙箱已清理，`8443` 已释放。

# 人工导入原型展示报告

## 展示快照

2026-12-04 15:23–15:32（Asia/Shanghai），采用已确认的「执行修改」模式。基线为 `main@b5386fe`，含已有工作树改动。覆盖 `SCN-01`、`REQ-01/02`、`AC-02` 和 `AC-18–26` 的原型可观察结果。原型、锁文件、配置和既有文档全程只读。报告写入状态为 `WRITTEN`。 [原型计划](/home/neil/Projects/forcast_system/prototype-plan.md) · [原型 manifest](/home/neil/Projects/forcast_system/prototype-manifest.md) · [规格验收标准](/home/neil/Projects/forcast_system/spec.md:169)

## 环境、命令和入口

- [已确认] 使用独立 Compose 项目 `forcast-prototype-showcase-s12blget`、三类合成账号和专属用户库。复用本机镜像和既有 localhost 验收证书，使用本轮独立签名密钥。四对登记样本直接读取，另生成 18 个补充样本。
- [已确认] Chromium `153.0.8010.12`、Playwright `1.65.1`。桌面 `1440×900` 完成双格式分支复验，四个视口均核验主流程和未核验退回。其余三个视口为 `768×1024`、`390×844`、`320×640`，统一按 100% 缩放。
- [观察] [HTTPS 登录入口](https://localhost:8443/prototype/manual-import/index.html#login) 实测返回 `200`，响应与源码 SHA-256 一致。未登录的 `GET /api/session` 返回 `401`。浏览器实测登录 `200`、授权复核 `200`、注销 `204`，四个入口片段均可进入。 [入口与会话说明](/home/neil/Projects/forcast_system/prototype-manifest.md:8)

```bash
HTTPS_PORT=8443 docker compose --env-file "$FORCAST_PROTOTYPE_ENV_FILE" \
  --project-name "$FORCAST_PROTOTYPE_COMPOSE_PROJECT" \
  -f deploy/compose.yaml up -d --pull never --no-build user-service gateway-service nginx
```

## 运行生命周期、清理和数据重置

- [已确认] 开始时 `8443` 空闲，新项目没有既有容器或卷。独立用户库基线为 3 个合成账号、0 条撤销记录。浏览器上下文的 `localStorage`、`sessionStorage` 和 Cookie 在通过的用例前后均为空。浏览器端业务数据按案恢复初态。
- [已确认] 展示后关闭 Chromium，解除请求阻断，按 manifest 停止六个服务，再用 `docker compose down --volumes` 移除本轮容器、网络和专属卷。停止前用户库有 49 条本轮撤销记录，随专属卷一并清除。
- [已确认] 本轮 Compose 资源全部清零，`127.0.0.1:8443` 可重新绑定。本轮子目录中的样本、浏览器缓存、诊断记录和临时密钥已清理。工作树状态、跟踪差异以及报告、锁文件、计划、manifest 和原型源码均通过复核。 [停止与重置说明](/home/neil/Projects/forcast_system/prototype-manifest.md:25)

## 展示脚本与实际覆盖

主路径按 `FLOW-01 → FLOW-02 → FLOW-03 → FLOW-04` 执行，再回放计划内分支。双格式使用相同数据和授权初态，同文件重提保留同一会话。 [流程步骤](/home/neil/Projects/forcast_system/prototype-plan.md:129) · [BV-01–15](/home/neil/Projects/forcast_system/prototype-plan.md:260)

| 流程 | 实际展示与恢复 |
|---|---|
| `FLOW-01` · `SCR-01/02` · `#login → #imports` | 用三个合成账号核对正常授权、错密、越权、退出和会话撤销。登录等待时重复登录按钮禁用。首次进入可见空批次。 |
| `FLOW-02` · `SCR-02/03` · `#imports → #batch` | 选择登记文件，观察校验等待与禁用。预览覆盖空选、错选、原批复用、另文件跳过、可继续提示，以及模板、无效行、同批人数和双标识冲突。退回后重新选文件。 |
| `FLOW-03` · `SCR-03` · `#batch` | 查看旧值、拟值和出处，逐字段填写依据并确认。核对提交等待、成功、未核验退回、旧预览退回及授权复核故障。按相应路径重选、重新核验或显式重试。 |
| `FLOW-04` · `SCR-02–04` · `#batch ↔ #publications` | 核对空结果、实际字段、未知值、出处和核验依据，比较生效或退回前后的记录，并从发布详情返回批次。 |

## 观察

下表以桌面 `1440×900` 为默认视口。四视口检查在末行单独标明。证据编号沿用原型计划。 [状态矩阵](/home/neil/Projects/forcast_system/prototype-plan.md:143)

| 标签与关联 | 触发、预期与实测 |
|---|---|
| [已确认] `SCR-01/02` · `FLOW-01` · `STATE-01/02` · `BV-01/10/15` | 在 `#login` 提交正确和错误凭据。预期错误留在登录页，授权用户进入工作区。实测错密返回 `401`，获准分析员进入 `#imports`。教师与异范围分析员的五类受限动作均被拒绝，撤销后返回登录。 |
| [已确认] `SCR-02/03` · `FLOW-02` · `STATE-03–06/08–10/16/17` · `BV-02–05/11/12` | 在 `#imports` 选双格式样本并到 `#batch` 核对。预期两种格式的决定一致，阻断问题定位明确。实测同文件返回原批次，另一文件的同发布行跳过。100 行样本定位第 8、45、92 行，模板和冲突案整批零生效。 |
| [已确认] `SCR-03` · `FLOW-03` · `STATE-07/11–13/18` · `BV-06–08/13` | 在 `#batch` 核验并提交。实测人数更新为 `5`，空白学历保留本科，旧空值补录经过核验。未核验案零生效，过期案保留另一操作写入的 `9`。仅阻断本次提交前的会话复核时零生效，解除后显式重试成功。 |
| [已确认] `SCR-03/04` · `FLOW-04` · `STATE-13–15` · `BV-02/09` | 在 `#publications` 核对两格式记录。招聘人数与原始发布日期的空值均显示「未知」，可展开出处并回到来源批次。隐私样本的获准技能可见，检查的 DOM 与无障碍树中未发现联系方式。 |
| [冲突] `SCR-04` · `FLOW-04` · `STATE-14/15` · `BV-14` | 四视口在 `#publications` 展开详情。预期焦点移到详情标题，实测详情已出现，标题未获得焦点。键盘仍可完成主流程、出处收起及退回恢复。四视口未见整页横向溢出。桌面抽查登录按钮文字对比度为 `5.90:1`、输入框边界为 `3.80:1`。 [详情与标题实现](/home/neil/Projects/forcast_system/prototype/manual-import/index.html:936) |

## 阻塞、冲突和限制

- [观察] 初启时两项应用未能从 Nacos 读取配置，会话接口返回 `502`。配置可读后，在同一独立沙箱重启应用，入口和会话链路恢复。结束前用户服务就绪探针为 `200`，网关为 `503`。另有一次 CSV 另文件用例等待页面超时，复跑通过。
- [观察] 首次诊断输出带出了本轮临时 Nacos 令牌。令牌仅用于已销毁的独立沙箱，本报告未保留令牌值。
- [观察] 文件选择按登记文件名匹配。行决定、核验、提交、记录、出处和过期变化来自合成数据与浏览器内存。账号认证使用沙箱内真实服务。`AC-24` 的证据限于展示侧，真实解析、事务、并发、持久留存及生产集成需独立验收。 [Mock 与非生产边界](/home/neil/Projects/forcast_system/prototype-manifest.md:71)

## 待反馈问题

- `FLOW-01 / STATE-02`　授权范围和拒绝提示是否足以判断下一步？
- `FLOW-02 / STATE-04/09`　可继续提示与整批退回是否容易区分？
- `FLOW-03 / STATE-11/12/18`　能否找到待核验字段以及失败后的恢复入口？
- `FLOW-04 / STATE-13–15`　能否从结果找到出处、核验依据和对应批次？

## 原始反馈

本轮尚未收到针对展示行为的反馈。未分配反馈编号或推断批准结论。

## 证据与下一阶段

本轮证据为会话中的 HTTPS 校验、`BV-01–15` 浏览器结果、键盘和 DOM 检查，以及 Docker、端口和工作树复核输出。后续反馈归纳可使用原始反馈和详情焦点复现记录。本版已按用户授权写入项目根目录的 `showcase-report.md`。
