# 正式工作区联调与八页验收

## 本机启动

在项目根目录使用已经配置的本地 `.env`。其中的 `COMPOSE_FILE` 包含基础部署、AI、课程服务和本机挂载配置。MySQL 使用当前项目的持久卷。单纯恢复已验收的环境可执行以下命令。

```sh
docker compose config --quiet
docker compose start
docker compose ps
```

首次按本机配置创建容器或替换部署产物时执行 `docker compose up -d --wait`。从浏览器打开 [正式登录页](https://localhost:30443/login)。浏览器和 API 请求均使用本机固定入口 30443。30081 供网关直连调试，4173 供独立的 Vite 开发服务使用。本机使用验收证书。在独立浏览器配置文件或隐私窗口中分别登录分析员、教师、专业负责人。停止联调用 `docker compose stop`，下次启动可回查已有批次、任务和审批。离线设计对照见[原型首页](../prototype/index.html)。

新建隔离部署时，先按工程计划准备 JDK 8、前端构建环境、会话签名密钥、服务间证书和四个数据库的独立凭据。构建命令为 `./backend/mvnw -f backend/pom.xml package` 和 `pnpm --dir frontend run build`。将构建好的五份 JAR 和前端 dist 作为固定版本挂载。课程与 AI 的内部证书用 `deploy/prepare-business-tls.sh` 在新目录中生成。设置 `REPORT_FONT_HOST_FILE` 指向支持中文并允许嵌入 PDF 的 TrueType 字体。旧 TokEasy 接入沿用 `TOKEASY_API_KEY`。系统管理中新建接入时，AI 服务使用 `MODEL_CREDENTIAL_KEY` 加密服务商密钥。此部署密钥为 32 字节随机值的 Base64 编码，应随数据库备份单独保管，恢复后继续使用同一值。`MODEL_ALLOWED_ENDPOINTS` 以逗号分隔允许的 HTTPS Base URL，默认仅开放 `https://tokeasy.ai/v1`。

空卷的 MySQL 初始化脚本建立服务账号与库。按各服务的 `src/main/resources/db/migration` 目录依版本应用 SQL，每个版本只执行一次。当前 user_db 到 V004、data_db 到 V018、ai_db 到 V004、curriculum_db 到 V003，其中 data_db 的 V002_1 位于 V002 与 V003 之间。已有卷只补缺少的版本。部署参数见[基础部署](compose.yaml)、[模型配置](business-compose.yaml)、[课程配置](curriculum-compose.yaml)和[架构与构建计划](../plan.md)。

业务工作区在 V017 后执行 `deploy/register-acceptance-files.sql` 登记仓库样例与已核实的历史合成批次。以后在业务库开展验收时，按原文件 SHA-256 登记新样例。隔离验收库使用独立登记表，以测试指定的业务输入核对汇总。

## 八页验收矩阵

下表的路径以已获授权的范围 `/scopes/101` 为例。对应 REST 请求经过同源网关，业务资源在 `/api/scopes/101` 下。验收样本均为合成记录。

| 页面 | 已接入的操作 | 已验证的请求与结果 |
| --- | --- | --- |
| 登录 `/login` | 五类用户以账号密码建立会话，从深链接进入授权范围 | `POST /api/session` 签发会话。教师重登返回获准页面，直接请求批次及原始发布返回 403。 |
| 产业数据看板 `/dashboard` | 按原始发布月、区域、岗位族筛选，查看去重发布、已知人数与缺失条数 | `industry-analysis` 的 4 条基准记录对应已知人数 900719925474099312345、缺失 3 条。分页大小为 1 时全量统计相同。 |
| 岗位与技能分析 `/analysis` | 从岗位查证据、确认技能、查看授权投影、发起并回查模型分析 | 教学接口只返回明确许可的字段。未获模型用途授权返回 403，授权后真实推理成功，重新登录可查到相同任务。失去模型密钥时有持久化失败原因。 |
| 数据导入与分析 `/imports` | 模板、上传、映射、预览、逐字段核验、整批提交与出处回查 | Excel、CSV 均经真实网关及 MySQL 核对。重复文件、并发提交、旧修订、撤权及依赖中断均有专门回归。 |
| 系统管理 `/management` | 账号与范围、来源用途、标签与模型配置、授权与业务审计；岗位标签复核在证据页办理 | 管理员写授权成功，旧版本返回 409，其余四类角色写入返回 403。审计员可回查操作人和版本。 |
| 专业调整建议 `/advice` | 负责人从获准岗位进入建议表单，提交理由并裁决；采纳且指定课程时生成待办 | `suggestions` 由课程库持久化。教师裁决返回 403，重复裁决返回 409。建议与课程待办关联同一岗位依据。 |
| 课程与技能点 `/courses` | 新建课程体系、直接建课、导出大纲、同步产业标签；教师提交后由负责人退回或批准 | `course-drafts`、`courses` 与 `course_audit` 跟踪教师、审批人和版本。实测退回重提与批准生效，教师自行批准返回 403。 |
| 报告与成果 `/reports` | 分析员撰稿，负责人审核发布，校内授权用户阅读、下载 PDF 和导出成果台账 | 发布前取 PDF 返回 404。两个同版本发布请求分别获 200 和 409。MySQL 回查为 PUBLISHED、第 3 版、作者 10101、审核人 20103。下载文件含中文正文、岗位依据与版本。 |

## 合成来源定期接入

在系统管理页选择已获准取得的来源，填写独立任务账号的用户 ID 与接入周期。账号需有目标范围的导入权限。将该账号的凭据通过环境变量 `SCHEDULE_ACCOUNT` 与 `SCHEDULE_PASSWORD` 注入执行进程，网关地址与 CA 指向同一独立项目。

在本地合成来源目录放入 UTF-8 CSV 和 `feed.json`。正常清单内容为 `{"status":200,"file":"source.csv"}`。CSV 使用同名标准表头，所有行的「来源渠道」均须匹配所选来源。运行以下命令领取到期任务并经 HTTPS 完成导入。

```sh
python3 deploy/jobs/synthetic-source.py --origin "$PLAYWRIGHT_BASE_URL" --ca "$NGINX_CERT_FILE" \
  --scope 101 --source 201 --feed "$SYNTHETIC_FEED" --once
```

省略 `--once` 可持续轮询。用状态 401、403、429 的本地清单分别模拟授权失效、拒绝、限流。暂停期间可以查阅既有数据。管理员核实来源授权后在系统管理页恢复，暂停原因和缺数期间可从历史查看。真实渠道接入另需该渠道授权。

## 课程与模型用途

管理员按来源批准教学字段、模型字段和负责人原始链接核验用途，并按生效课程版本授权模型使用。课程生成仅使用该版本正文、技能点和同时获准教学及模型用途的岗位字段。生成后由教师核实、提交，负责人审批。新生效版本需重新授权。技能候选与已核实的课程覆盖都关联岗位版本，依据收紧后重新按可见字段投影。

## 重跑与证据

浏览器测试会重置测试项目的授权和导入数据，只在独立的验收 Compose 项目中执行。核对独立 MySQL/Redis 卷、HTTPS 地址和 Vite 代理，设置合成账号密码、BCrypt 哈希和测试项目名。默认回归使用没有模型凭据的独立栈，在 frontend 目录执行以下命令。

```sh
pnpm exec playwright test --workers=1 --timeout=90000
```

缺少模型运行凭据时可验证失败留存。真实模型验收需明确批准输入和端点，分别以 `ACCEPT_REAL_MODEL=1` 选择原抽取套件的成功分支，或以 `ACCEPT_REAL_COURSE=1` 运行 [增量验收](../frontend/tests/e2e/governance-increments.spec.ts) 的真实抽取与课程草稿场景。

逐字段核验与出处回查见 [review-import](../frontend/tests/e2e/review-import.spec.ts)，并发及故障见 [import-failures](../frontend/tests/e2e/import-failures.spec.ts)，统计对账见 [industry-analysis](../frontend/tests/e2e/industry-analysis.spec.ts)，权限与推理见 [access-management](../frontend/tests/e2e/access-management.spec.ts) 和 [model-tasks](../frontend/tests/e2e/model-tasks.spec.ts)。[跨角色课程与报告验收](../frontend/tests/e2e/course-reports.spec.ts)通过独立会话验证页面，并将下载的 PDF、CSV 保存在 Playwright 用例输出目录。各里程碑运行结果记录在[任务清单](../tasks.md#正式八页业务增量)。

本机验收覆盖隔离服务、合成账号和真实第三方推理。校内部署的域名、受信任证书、生产账号和来源数据的实际授权由部署环境提供。
