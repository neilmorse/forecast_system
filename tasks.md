# 人才智库系统 · 人工导入实施任务

## 预检报告

| 检查项 | 结论 |
| --- | --- |
| 一致性 | 当前范围为 SCN-01 中 REQ-01、REQ-02 的人工导入链路。规格与计划的当前验收均为 AC-02、AC-18 至 AC-31，共 15 项。登录与最小授权服务于本次导入，完整账户管理及审计另行排期。 |
| 技术栈 | 实际 JDK 8、Maven 3.9.16 Wrapper、Spring Boot 2.7.18、Spring Cloud 2021.0.9、Gateway 3.1.9/WebFlux、业务服务 Spring MVC/Security、MyBatis、MapStruct、MySQL 8.4/InnoDB、Nacos、Redis、POI 和 Commons CSV。前端为 Node 24.x、pnpm 12.22.0、Vue 3、Vite 8、TypeScript、Pinia、Nginx。测试使用 JUnit 5、Mockito 4、MockMvc、WebTestClient、Vitest、Vue Test Utils 和 Playwright。版本锁定以计划 §6 为准。 |
| 项目根 | `/home/neil/Projects/forcast_system`。以下路径均相对于该目录。 |
| 文件归属 | 三个后端分别在 `backend/gateway-service/`、`backend/user-service/`、`backend/data-service/`。前端在 `frontend/`，传输类型在 `frontend/src/api/types/`，HTTP Mock 在 `frontend/tests/mocks/`。共享 JSON 在 `tests/fixtures/contracts/`，双格式合成样本在 `tests/fixtures/imports/`，浏览器用例在 `frontend/tests/e2e/`。 |
| 验收基线 | 范围独立的合成账号和来源，标准／异名表头 × XLSX／UTF-8 CSV 四组文件分别重置两个业务库及授权。领域用语沿用规格中的招聘发布、来源证据、导入批次、列映射、字段差异、分析缺项和核验依据。范围控制、字段投影和正式写入均由服务端裁决。 |

依据为 [业务范围与统一模板](./spec.md#范围边界)、[当前验收标准](./spec.md#当前里程碑人工导入)、[工程根目录与文件归属](./plan.md#工程根目录与文件归属)、[架构追踪编号](./plan.md#架构追踪编号)、[端到端里程碑](./plan.md#端到端里程碑)、[项目宪法](./.codex/rules/constitution.md) 和 [执行协议](./AGENTS.md)。

## 里程碑导航

| 切片 | 任务 | 可运行的出口 |
| --- | --- | --- |
| [新版 M1 待办](#新版-m1-待办) | T112–T148 | 下载模板 → 上传建批 → 保存映射 → 重传校验 → 提交 → 最近任务。T148 验收四组合成文件。 |
| [新版 M2 待办](#新版-m2-待办) | T149–T152 → T082–T088 | 同批改映射、重新核验与整批提交，T088 验收正式 Vue 链路。 |
| [新版 M3 待办](#新版-m3-待办) | T153–T155 → T109–T111 | 双会话和真实依赖故障验证，经 T109 至 T110 回归 15 项 AC，T111 登记交付。 |

## 本地开发构建不变项

从项目根执行下列命令。工具版本和依赖约束以[计划第 6 节](./plan.md#版本适配与验证门槛)为准。

| 不变项 | 固定约束 | 验证与负责的任务 |
| --- | --- | --- |
| 后端工具链 | 宿主机使用实际 JDK 8 编译、测试和运行，发行版和更新号可不同。仓库 Wrapper 固定 Maven 3.9.16。 | T001 用 `./backend/mvnw -v` 核对 Maven 3.9.16 和 Java 1.8，再运行 `./backend/mvnw -f backend/pom.xml verify`。T004 用 JDK 8 的 `javap -verbose` 检查三个入口类均为 major version 52。 |
| 后端模块与依赖 | 父 POM 聚合网关、用户、数据三个服务，基础包分别为 `com.yt.gateway`、`com.yt.user`、`com.yt.data`。父 POM 管理 Boot 2.7.18 和 Cloud 2021.0.9，Gateway 解析为 3.1.9。需显式选定的依赖补丁经首次兼容性验证后写入 POM。 | T001 检查 Wrapper 配置，运行 `./backend/mvnw -f backend/pom.xml help:effective-pom` 和 `./backend/mvnw -f backend/pom.xml dependency:tree`。T004 核对入口类包名及源码路径。 |
| 前端工具链 | 宿主机使用 Node 24.x、pnpm 12.22.0。`frontend/package.json` 声明 `engines.node` 为 `24.x`、`packageManager` 为 `pnpm@12.22.0`。Vue 3、Vite 8 等依赖由提交的 `frontend/pnpm-lock.yaml` 固定。 | T002 核对 `node -v`、`pnpm --version`。从干净工作区执行 `pnpm --dir frontend install --frozen-lockfile`、`pnpm --dir frontend run typecheck`、`pnpm --dir frontend run build`，核对锁文件内容与安装前一致。 |
| 本地联调 | Compose 提供 MySQL 8.4/InnoDB、独立的 `user_db` 与 `data_db`、Nacos、Redis，以及端到端验收使用的 Nginx 同源入口。Vite 和 Nginx 都将 `/api` 转发至网关。 | T003 执行 `docker compose -f deploy/compose.yaml config --quiet`，启动基础设施后分别用两个业务账号连接数据库并核对权限。T060 记录旧版联调，T148 经 Nginx 和 Vite 复验新版登录与批次请求。 |

## 执行与取证

- 依赖栏列直接前置，传递依赖一并生效。按上表链接进入新版待办，依表中前置关系自上而下执行。已完成编号表示可复用的历史基线，新版待办图不递归展开它们的旧排期依赖。`[P]` 标出起步时可并行且写入文件不重叠的任务。每项列主要产物，出口验证列执行或补充的用例文件。旧版 Phase 1–7 保留 101 项已完成任务和原始证据。T060 证明旧版“上传即预览”；T089 已有后端证据，原列 T088 是当时排期。下文标为“旧版待办摘录”的十条仅供追溯，现行任务在新版 M1–M3 各出现一次。
- **红灯 → 绿灯** 成对执行。用例名称或 JUnit 显示名直接引用 AC 编号和规格中的行为描述。先运行所列测试，保留输入、期望与实际差异。对已有行为保留通过的回归断言，对此次新增的行为观察红灯。可先提供最小可编译签名，让失败落在契约或行为断言上。依赖未启动、编译失败、缺少测试数据均不能充当行为红灯。绿灯任务复跑同组用例并回归被改模块的既有测试。
- JUnit 定向命令从项目根执行。需要联调时先启动基础设施和用例所依赖的服务，在专用测试库装载该场景的初始基线。持久化、锁和回滚使用真实 MySQL 8.4/InnoDB；Service 单测可用 Mockito 4 模拟 Mapper、Clock 或内部 HTTP。前后端契约共读同一份 JSON。
- 纯配置和样本准备以各任务的检查结果验收。集成验证与里程碑出口复验已交付行为。浏览器用例执行方式为 `pnpm --dir frontend exec playwright test tests/e2e/<文件名>`，从同源前端地址进入。出口出现失败时记录对应 AC 和复现条件，修复后复跑再勾选。
- 后续若修改公开路由或 DTO，在同一变更中同步 Controller、前端类型与 Service、JSON 样例，并通过 MVC 契约、前端类型检查和对应联调。B1–B5 的合成条件仅适用于开发验收。

## Phase 1 · M1 · 构建基线与验收输入（旧契约实施记录）

- [x] T001 [ARCH-01] [ARCH-10] [Phase 1] [Size: M] [P] **配置** 建立三模块 Maven reactor 和 Maven 3.9.16 Wrapper，在父 POM 统一管理 Boot 2.7.18、Cloud 2021.0.9、Java 8 以及计划指定的持久化、解析及测试依赖。
  - 依赖：无。主要文件：`backend/pom.xml`、`backend/mvnw`、`backend/.mvn/wrapper/maven-wrapper.properties`、`backend/gateway-service/pom.xml`、`backend/user-service/pom.xml`、`backend/data-service/pom.xml`。
  - 验证：在宿主机实际 JDK 8 下执行上表的 Wrapper 版本、有效 POM、依赖树和 verify 命令，核对 Wrapper 配置。完成判据：版本输出同时显示 Maven 3.9.16 和 Java 1.8，三个子模块可构建，Gateway 解析为 3.1.9。MyBatis Starter 2.3.x、MapStruct 1.6.3、POI 5.x、Commons CSV、Connector/J 和 Java 8 相容补丁均可复现。来源：`plan.md` §1 工程根目录与文件归属、§6 版本适配与验证门槛。

- [x] T002 [ARCH-07] [ARCH-10] [Phase 1] [Size: M] [P] **配置** 建立 Node 24.x、pnpm 12.22.0、Vue 3/Vite 8 工程，在 package.json 声明上表的工具版本，生成并提交锁文件，配置 Vite 将相对 /api 代理至网关，接入 TypeScript、Pinia、Vue 路由、Vitest、Vue Test Utils 和 Playwright。
  - 依赖：无。主要文件：`frontend/package.json`、`frontend/pnpm-lock.yaml`、`frontend/tsconfig.json`、`frontend/vite.config.ts`、`frontend/index.html`、`frontend/src/main.ts`、`frontend/src/App.vue`、`frontend/playwright.config.ts`。
  - 验证：用 `node -v` 和 `pnpm --version` 核对版本，从干净工作区执行 `pnpm --dir frontend install --frozen-lockfile`、`pnpm --dir frontend run typecheck` 和 `pnpm --dir frontend run build`。完成判据：锁文件与安装前一致且可重复构建，测试工具可加载配置，构建输出有 SPA 入口。来源：`plan.md` §1 工程根目录与文件归属、§6 版本适配与验证门槛。

- [x] T003 [ARCH-01] [ARCH-08] [ARCH-10] [Phase 1] [Size: M] [P] **配置** 用 Compose 配置合成联调环境的 MySQL 8.4 双库、独立库账号、Nacos、Redis、三个 Java 8 服务的内网启动配置、SPA 构建产物挂载及 Nginx HTTPS 同源入口；密钥、凭据和证书由环境注入。
  - 依赖：无。主要文件：`deploy/compose.yaml`、`deploy/nginx/nginx.conf`。
  - 验证：执行 `docker compose -f deploy/compose.yaml config --quiet` 校验配置并在联调容器中运行 `nginx -t`，启动基础设施后分别用两个业务账号连接数据库并核对库权限。完成判据：数据服务账号仅可操作 data_db，用户服务账号仅可操作 user_db；两库为 InnoDB，公开入口仅转发白名单所需路径，服务端口限内网。来源：`plan.md` §2 部署拓扑与服务边界、§3 前后端联动验证约束、§4 配置与环境。

- [x] T004 [ARCH-01] [ARCH-10] [Phase 1] [Size: M] **配置** 建立网关 WebFlux、用户和数据 MVC 启动入口，按所属服务绑定配置和数据源，启用 MapStruct 未映射边界字段编译检查。
  - 依赖：T001、T003。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/GatewayApplication.java`、`backend/user-service/src/main/java/com/yt/user/UserApplication.java`、`backend/data-service/src/main/java/com/yt/data/DataApplication.java`、`backend/gateway-service/src/main/resources/application.yml`、`backend/user-service/src/main/resources/application.yml`、`backend/data-service/src/main/resources/application.yml`。
  - 验证：用仓库 Wrapper 打包三模块，核对三个入口类声明的包名与上列源码路径一致，再用 JDK 8 的 `javap -verbose` 检查入口类，在合成环境分别启动。完成判据：三个入口的 major version 均为 52；网关不依赖业务库，两个 MVC 服务使用 javax API。来源：`plan.md` §1 工程根目录与文件归属、§6 版本适配与验证门槛。

- [x] T005 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-10] [Phase 1] [Size: M] **样本** 准备可重置的合成基线：分析员、错误角色、独立授权范围与来源，以及同一逻辑数据的双格式有效和百行错误文件。
  - 依赖：T003。主要文件：`tests/fixtures/imports/baseline.json`、`tests/fixtures/imports/valid.xlsx`、`tests/fixtures/imports/valid.csv`、`tests/fixtures/imports/invalid-100.xlsx`、`tests/fixtures/imports/invalid-100.csv`。
  - 验证：独立读取两种格式并对照 baseline 的字段、顺序、逻辑行号，核对两组独立授权的预置清单。完成判据：两种文件表示相同业务数据；有效样本含未知人数和日期，100 行样本恰有 AC-18 的三种错误；清单标明每次重置所需的账号、范围和来源。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §1 Spec 审查 B1–B4、§5 表格驱动设计示例。

## Phase 2 · M1 · 登录、授权与双格式新增后端

- [x] T006 [REQ-01] [REQ-02] [AC-02] [AC-25] [ARCH-08] [Phase 2] [Size: M] **红灯** 编写 Nacos 注册、订阅和配置校验的失败测试。用真实 Nacos 验证注册、实例快照变化和缺失必要配置时的启动结果。
  - 依赖：T004、T003。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/config/ServiceDiscoveryTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=ServiceDiscoveryTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-25；`plan.md` §2 部署拓扑与服务边界、§4 配置与环境、§6 版本适配与验证门槛。

- [x] T007 [REQ-01] [REQ-02] [AC-02] [AC-25] [ARCH-08] [Phase 2] [Size: M] **绿灯** 通过官方 Nacos Java SDK 注册三个实例并接入非敏感配置；网关订阅实例，两个业务服务校验所属数据库与必要环境配置。
  - 依赖：T006。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/config/ServiceDiscovery.java`、`backend/user-service/src/main/java/com/yt/user/config/ServiceRegistration.java`、`backend/data-service/src/main/java/com/yt/data/config/ServiceRegistration.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=ServiceDiscoveryTest test`。完成判据：合成基线的注册可发现，实例变化可见，缺配置或连错业务库显式失败。来源：`spec.md` AC-02、AC-25；`plan.md` §2 部署拓扑与服务边界、§4 配置与环境、§6 版本适配与验证门槛。

### T006–T007 验证证据

在实际 JDK `1.8.0_514`、Maven Wrapper `3.9.16`、启用鉴权的 Nacos Server `2.5.5` 和 MySQL `8.4` 上运行。正式红灯和绿灯均通过独立 SDK 预检，验证配置发布与读取、探针实例注册和订阅事件。首次预检发现发布后的读取存在传播延迟，正式两次运行均等待配置可读。从红灯到绿灯，`ServiceDiscoveryTest.java` 的 SHA-256 均为 `46fae89b9fffe4142a980d19e6f5876a7588f41286660ae716050c5c99b23b15`。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| 三个服务注册及注销 | 三个应用已启动，Nacos 查得实例 `[]`。 | 三个注册项的 IP、实际监听端口和配置集群与期望一致，应用关闭后注册项消失。 |
| 网关实例订阅快照 | 已向 Nacos 注册端口 `18091`，网关快照仍为 `[]`。 | 网关快照加入端口 `18091`，实例注销后从快照移除。 |
| 网关缺失环境配置 | 无配置的分组仍可启动。 | 启动失败并指明分组和缺失的 `forcast-system.properties`。 |
| 两个业务服务缺少数据库密码 | 缺少 `DB_PASSWORD` 时均可启动。 | 两个进程均非零退出，指出 `DB_PASSWORD`，未注册。 |
| 两个业务服务连接错误业务库 | 凭据有效但连接对方业务库时均可启动。 | 两个进程均非零退出，报告预期与实际库名，未注册。 |
| Maven 结果 | `Tests run: 7, Failures: 7, Errors: 0, Skipped: 0`，`BUILD FAILURE`。 | `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。 |

复跑时启动独立的 Nacos 和 MySQL，初始化 Nacos 鉴权并从部署环境导入 `NACOS_USERNAME`、`NACOS_PASSWORD`、`USER_DB_PASSWORD`、`DATA_DB_PASSWORD`、`REDIS_PASSWORD`。用户服务子进程通过 `JWT_PRIVATE_KEY_FILE` 读取临时测试签名密钥。网关和数据服务还需要配置 JWT 公钥及下文 T016–T019 所列的数据服务 TLS 参数。宿主机测试可用临时 Compose 覆盖将 Nacos 和 MySQL 接入 `ingress` 网络，并将 HTTP、gRPC 和 MySQL 端口仅映射到回环地址。Nacos gRPC 的宿主机端口须比 HTTP 大 1000。测试自动创建独立的 Nacos 分组和配置。 [Nacos 2.5 鉴权说明](https://nacos.io/docs/v2.5/manual/admin/auth/)

```bash
export NACOS_TEST_SERVER_ADDR=127.0.0.1:18848
export NACOS_TEST_DB_PORT=13306
./backend/mvnw -f backend/pom.xml -pl user-service,data-service -DskipTests package
./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=ServiceDiscoveryTest test
```

用 Compose 启动三个应用前，向 `NACOS_GROUP` 对应分组发布 `forcast-system.properties`，内容如 `cluster-name=DEFAULT`。三个应用在启动时读取此非敏感配置。Nacos 凭据和数据库密码继续由环境注入。

完整 Maven reactor 复验通过，包含上述 7 项 Nacos 测试与 3 项双格式样本测试。Compose 配置检查通过，三个应用在独立联调分组均注册为健康实例，注册 IP 和 `8080` 端口与容器内监听一致。

- [x] T008 [REQ-01] [AC-25] [ARCH-01] [ARCH-04] [Phase 2] [Size: S] **红灯** 编写账号、角色、范围及令牌撤销持久化的失败测试。用真实 user_db 验证预置授权、不同范围、停用账号及撤销令牌的查询结果。
  - 依赖：T004、T005。主要文件：`backend/user-service/src/test/java/com/yt/user/mapper/UserAccessMapperTest.java`、`backend/user-service/src/test/resources/application-test.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=UserAccessMapperTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

- [x] T009 [REQ-01] [AC-25] [ARCH-01] [ARCH-04] [Phase 2] [Size: M] **绿灯** 建立用户库所属表、MyBatis 查询及合成账号种子，提供按主体和令牌查当前授权的入口。
  - 依赖：T008。主要文件：`backend/user-service/src/main/resources/db/migration/V001__user_access.sql`、`backend/user-service/src/main/java/com/yt/user/mapper/UserAccessMapper.java`、`backend/user-service/src/test/resources/fixtures/accounts.sql`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=UserAccessMapperTest test`。完成判据：测试库从空库迁移并重置后，角色、范围和撤销状态均可区分。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

### T008–T009 验证证据

使用实际 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和两个独立的 MySQL `8.4.13` 实例。红灯由临时 SQL 在真实 `user_db` 中准备五张 InnoDB 表，测试确认合成账号、角色、范围授权已经装载后才调用 Mapper。绿灯在另一套空 `user_db` 应用 `V001__user_access.sql` 后复跑。两次运行的测试源码、测试配置及种子 SQL 的 SHA-256 一致，JUnit 报告中的七个用例相同。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| 登录账号 | `findAccountByUsername` 缺少绑定语句。 | 精确用户名返回账号和可验证的算法标记哈希，大小写变体、尾随空格和未知用户名无匹配。 |
| 主体、角色和授权范围 | `findUserAccessBySubject` 缺少绑定语句。 | 两名数据分析员各自只读到预置范围，教师角色可区分。停用、撤权后重查能读到当前状态，多角色多范围结果无重复。 |
| 令牌撤销 | `findUserAccessByToken` 缺少绑定语句。 | 同一令牌 ID 在撤销前后的结果可区分，大小写和尾随字节变化均不匹配。 |
| Maven 结果 | `Tests run: 7, Failures: 7, Errors: 0, Skipped: 0`，`BUILD FAILURE`。 | `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。 |

部署时使用 `user_service` 对空 `user_db` 显式应用版本化 SQL。下面示例使用 Compose 中的 MySQL 及其环境凭据。

```bash
docker compose -f deploy/compose.yaml exec -T mysql \
  sh -ec 'MYSQL_PWD="$USER_DB_PASSWORD" mysql -h 127.0.0.1 -u user_service --default-character-set=utf8mb4 user_db' \
  < backend/user-service/src/main/resources/db/migration/V001__user_access.sql
```

复跑测试时，令 `USER_DB_TEST_URL` 指向已应用迁移的专用空 `user_db`，通过 `USER_DB_TEST_PASSWORD` 注入库密码，并为 T005 的三名合成用户提供 `SYNTHETIC_ANALYST_A_PASSWORD`、`SYNTHETIC_ANALYST_B_PASSWORD`、`SYNTHETIC_TEACHER_A_PASSWORD`。测试生成算法标记的 BCrypt 哈希，在同一数据库会话装载 `accounts.sql`，每个用例结束后回滚种子与修改。复跑后核对五张表均无残留行。

```bash
./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=UserAccessMapperTest test
```

完整 Maven reactor 回归通过，17 项测试全部通过。真实 MySQL 验证了非法账号状态和角色（3819）、无父记录的范围授权（1452）及重复用户名（1062）均被拒绝。复验后五张表的行数均为 0。

- [x] T010 [REQ-01] [AC-25] [ARCH-04] [Phase 2] [Size: S] **红灯** 编写会话服务的失败测试。用固定测试密钥与 Clock 覆盖凭据成功/失败、到期、登出撤销及随后查询会话。
  - 依赖：T009。主要文件：`backend/user-service/src/test/java/com/yt/user/service/SessionServiceTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=SessionServiceTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

- [x] T011 [REQ-01] [AC-25] [ARCH-04] [Phase 2] [Size: M] **绿灯** 实现账号校验、短期 JWT 签发、按令牌 ID 撤销及会话范围查询。令牌包含服务端核验所需的签发者、受众、有效期和 ID。
  - 依赖：T010。主要文件：`backend/user-service/src/main/java/com/yt/user/service/SessionService.java`、`backend/user-service/src/main/java/com/yt/user/security/TokenService.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=SessionServiceTest test`。完成判据：私钥仅由用户服务读取；会话反映当前身份和范围，已撤销或过期令牌被拒绝。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

### T010–T011 验证证据

实际 JDK `1.8.0_514` 及 Maven Wrapper `3.9.16` 下运行。红灯先提供可编译的会话服务签名，测试用独立签名器和固定 RSA 密钥生成查询及登出令牌，并用 `Clock.fixed` 测量到期边界。红绿灯的 `SessionServiceTest.java` SHA-256 均为 `791ea48d9d3be40a9abebefa7ec412ab55a330564d75cdae39a832191b506ce8`，固定密钥也通过哈希一致性检查。JUnit 报告包含相同的 21 个用例。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| 凭据与 JWT 签发 | 正确凭据应建立会话，错误密码、未知或停用账号应收到相同认证错误，均命中未实现断言。 | 正确凭据签发的 RS256 JWT 可用公钥验证，签发者、受众、主体、签发时间、到期时间和令牌 ID 均通过断言，错误凭据被统一拒绝。 |
| 到期和会话查询 | 到期前、边界、到期后及当前授权查询均命中未实现断言。 | 到期前可查询，到期时刻及之后拒绝。无效令牌先于持久化查询被拒绝，当前角色和范围重查可见，数据库异常显式传播。 |
| 登出撤销 | 登出写入、再次使用和并发撤销场景均命中未实现断言。 | 写入令牌 ID 与原 UTC 到期时间，随后查询及再次登出被拒绝。重复撤销和写入前账号停用均被拒绝。 |
| Maven 结果 | `Tests run: 21, Failures: 21, Errors: 0, Skipped: 0`，`BUILD FAILURE`。 | `Tests run: 21, Failures: 0, Errors: 0, Skipped: 0`，`BUILD SUCCESS`。 |

```bash
./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=SessionServiceTest test
```

用户服务通过 `JWT_PRIVATE_KEY_FILE` 读取部署注入的未加密 PKCS#8 RSA PEM 文件。当前签发者为 `user-service`，受众为 `forcast-system`，有效期为 15 分钟。固定合成密钥位于测试资源中，实际运行 JAR 的资源检查确认其中无测试密钥，启动烟测确认变量缺失时用户服务显式失败。

完整 Maven reactor 回归通过，39 项测试全部通过。真实 MySQL 8.4.13 验证撤销语句保存了原 UTC 到期时间，重复令牌 ID 触发唯一键错误，停用或未知账号写入 0 行。真实 Nacos 2.5.5 回归复验了用户服务读取部署密钥后的正常启动和注册。

- [x] T012 [REQ-01] [AC-25] [ARCH-04] [ARCH-06] [Phase 2] [Size: S] **红灯** 编写会话 HTTP 契约的失败测试。用 MockMvc 核对 POST/GET/DELETE /api/session 的 200/200/204、非法结构 400、凭据或令牌无效 401、Bearer 类型、到期时间及禁止缓存。
  - 依赖：T011。主要文件：`backend/user-service/src/test/java/com/yt/user/controller/SessionControllerTest.java`、`tests/fixtures/contracts/session.json`、`backend/user-service/src/test/resources/application-test.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=SessionControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

### T012 验证证据

实际 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 下运行 `SessionControllerTest`。MockMvc 使用 MVC 和 Spring Security 过滤链，以 Mapper 替身提供合成授权，复用 T011 的固定签名密钥和时钟。登录请求与成功响应共用 `tests/fixtures/contracts/session.json`，GET 的期望体复用其中的 `loginResponse.session`。测试在状态正确后继续断言 Bearer、到期时间、字符串标识、`Cache-Control: no-store`、登出空响应及同一令牌随后被拒绝。

| 输入 | 期望状态 | 红灯实际 |
| --- | --- | --- |
| 正确凭据 `POST /api/session` | `200` | `403` |
| 有效 Bearer `GET /api/session` | `200` | `401` |
| 有效 Bearer `DELETE /api/session` | `204` | `403` |
| `POST` JSON 缺字段、类型错误或语法错误，共四例 | `400` | 四例均 `403` |
| `POST` 结构合法、密码错误 | `401` | `403` |
| `DELETE` 缺少、携带无效或已过期的令牌，共三例 | `401` | 三例均 `403` |
| `GET` 缺少、携带无效或已过期的令牌，共三例 | `401` 且禁止缓存 | 三例通过 |

定向测试为 `Tests run: 14, Failures: 11, Errors: 0, Skipped: 0`，`BUILD FAILURE`。11 项失败均位于 HTTP 状态断言。`SessionControllerTest.java` 的 SHA-256 为 `a045a1664fecb1ac1c5ccffc6590838929025d808b2ce7051bfbd43442382fec`，供 T013 复跑核对。现有 `SessionServiceTest` 单独复跑，21 项全部通过。

- [x] T013 [REQ-01] [AC-25] [ARCH-04] [ARCH-06] [Phase 2] [Size: M] **绿灯** 按共享 JSON 样例实现三个会话路由、无缓存响应和安全映射。
  - 依赖：T012。主要文件：`backend/user-service/src/main/java/com/yt/user/controller/SessionController.java`、`backend/user-service/src/main/java/com/yt/user/controller/SessionDtoMapper.java`、`backend/user-service/src/main/java/com/yt/user/security/SessionSecurity.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=SessionControllerTest test`。完成判据：成功体与 SessionView 样例一致；注销后用同一令牌查询返回 401。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T014 [REQ-01] [AC-25] [ARCH-04] [Phase 2] [Size: M] **红灯** 编写内部授权契约的失败测试。核对 POST /internal/authorizations/check 的服务身份、同一 Bearer JWT、scopeId 和 action；覆盖五种操作、错误角色/范围、撤权与已撤销令牌。
  - 依赖：T013。主要文件：`backend/user-service/src/test/java/com/yt/user/controller/AuthorizationControllerTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=AuthorizationControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

- [x] T015 [REQ-01] [AC-25] [ARCH-04] [Phase 2] [Size: M] **绿灯** 实现内部双向 TLS 准入和实时账号、令牌、角色、范围检查。
  - 依赖：T014。主要文件：`backend/user-service/src/main/java/com/yt/user/controller/AuthorizationController.java`、`backend/user-service/src/main/java/com/yt/user/service/AuthorizationService.java`、`backend/user-service/src/main/java/com/yt/user/security/InternalServiceSecurity.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=AuthorizationControllerTest test`。完成判据：允许返回 204，用户身份失效为 401、无角色或范围为 403；缺少可信服务身份不能访问接口。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

### T013–T015 验证证据

使用 JDK `1.8.0_514` 和 Maven Wrapper `3.9.16` 运行。T013 原样复跑 T012 的 `SessionControllerTest`，14 项由 11 项断言失败转为全部通过。T015 加入内部授权控制器后，该会话测试将 MVC 切片限定到会话控制器，保留原断言。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| 五种获准操作 | 期望 `204`，实际均为 `401`。 | 携带同一已签名 JWT 返回 `204`，MyBatis 查询使用该 JWT 的主体和令牌 ID。 |
| 拒绝与撤权 | 服务身份不可信时实际返回 `401`，尚未达到 `403` 断言。撤权场景未通过首次获准请求的 `204` 断言。 | 同一令牌遇到角色或范围撤销返回 `403`，遇到账号停用、消失或令牌撤销返回 `401`。拒绝响应体为空。 |
| 请求结构 | 无效 `scopeId` 或 `action` 期望 `400`，实际为 `401`。 | 返回 `400`，未查询账号及授权。 |
| `AuthorizationControllerTest` | 25 项中 22 项断言失败，0 项执行错误。 | 使用同一测试文件复跑，25 项通过。 |

`AuthorizationControllerTest.java` 红绿灯的 SHA-256 均为 `c16f5f70fc89e01a49fc5af2786a9acb7a69c396295c11f893aff72c212660cc`。`InternalAuthorizationTlsTest` 的 6 项真实连接测试通过，覆盖可信 `data-service` 获准、缺少证书和不可信证书握手失败、其他受信服务和普通 HTTP 被拒绝，以及授权查询异常返回 `500`。在专用 MySQL 8.4.13 测试库上执行 `./backend/mvnw -f backend/pom.xml -pl user-service verify`，74 项通过，0 项跳过。`docker compose -f deploy/compose.yaml config --quiet` 检查通过。

Compose 内部授权入口为 `https://user-service:8443/internal/authorizations/check`。通过 `AUTHORIZATION_TLS_KEY_STORE_FILE`、`AUTHORIZATION_TLS_TRUST_STORE_FILE` 注入 PKCS#12 文件，并通过对应的 `AUTHORIZATION_TLS_KEY_STORE_PASSWORD`、`AUTHORIZATION_TLS_TRUST_STORE_PASSWORD` 注入口令。服务端证书匹配 `user-service`，受信客户端叶证书的 DNS SAN 匹配 `data-service`。请求的 `scopeId` 使用字符串，`action` 为 `UPLOAD`、`PREVIEW`、`CONFIRM`、`SUBMIT` 或 `QUERY_RESULT`。

- [x] T016 [REQ-01] [AC-25] [ARCH-04] [ARCH-06] [Phase 2] [Size: M] **红灯** 编写公开路由与 JWT 边界的失败测试。用 WebTestClient 验证登录及合法请求转发、无效签名/签发者/受众/有效期、内部路径隔离、客户端身份头清除和写请求不自动重放。
  - 依赖：T007、T013。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/security/PublicRoutesTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=PublicRoutesTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

- [x] T017 [REQ-01] [AC-25] [ARCH-04] [ARCH-06] [Phase 2] [Size: M] **绿灯** 实现发现驱动的白名单路由和 JWT 校验，保留 /api 与 Bearer 头，清除外来身份转发头。
  - 依赖：T016。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/security/GatewaySecurity.java`、`backend/gateway-service/src/main/java/com/yt/gateway/config/PublicRoutes.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=PublicRoutesTest test`。完成判据：合法请求仅到预期下游，未认证请求返回 401，内部路径不可从公开入口到达。来源：`spec.md` AC-25；`plan.md` §3 REST 路由、§4 身份与服务信任。

- [x] T018 [REQ-01] [REQ-02] [AC-25] [ARCH-04] [ARCH-08] [Phase 2] [Size: M] **红灯** 编写数据服务身份校验与权限调用的失败测试。验证本服务 JWT 签名、签发者、受众、有效期及带超时的 mTLS 调用；断言原 JWT、scopeId、action，覆盖 204、401、403、超时和断连。
  - 依赖：T015、T007。主要文件：`backend/data-service/src/test/java/com/yt/data/security/AuthorizationClientTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AuthorizationClientTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §2 事务与并发、§3 REST 路由、§4 身份与服务信任。

- [x] T019 [REQ-01] [REQ-02] [AC-25] [ARCH-04] [ARCH-08] [Phase 2] [Size: M] **绿灯** 使用 Spring Security 验证令牌，以 RestTemplate 调用当前用户权限接口并保留拒绝或依赖失败语义。
  - 依赖：T018。主要文件：`backend/data-service/src/main/java/com/yt/data/security/AuthorizationClient.java`、`backend/data-service/src/main/java/com/yt/data/security/DataServiceSecurity.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AuthorizationClientTest test`。完成判据：权限故障产生 503 并阻止业务继续；数据服务不直接访问 user_db。来源：`spec.md` AC-25；`plan.md` §2 事务与并发、§3 REST 路由、§4 身份与服务信任。

### T016–T019 验证证据

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| `PublicRoutesTest` | 28 项中 21 项断言失败，0 项执行错误。公开登录实际返回 `403`，合法转发实际返回 `401` 或 `403`。 | 28 项通过。合成发现实例接收原 `/api` 路径、查询参数及 Bearer JWT。非白名单路径无下游调用，非法令牌返回 `401`，伪造身份头被清除，提交遇上游 `503` 或断连均只发送一次。 |
| `AuthorizationClientTest` | 14 项断言失败，0 项执行错误。原过滤链返回 `403`，无内部授权请求。 | 14 项通过。真实 TLS 对端核验 `data-service` 客户端证书，收到原 JWT、字符串 `scopeId` 和 `action`。MockMvc 的提交探针仅在上游 `204` 时继续，`401/403` 原样保留，超时、断连及非预期状态返回 `503`。 |

合成发现与提交探针仅在各自测试配置中启用。隔离配置后，用实现前基线复跑红灯，并以相同测试文件验证绿灯。`PublicRoutesTest.java` 的 SHA-256 为 `cc18192bcf037b5133e6e1941d66f65ad816d16acc4dd8df01e1dfe73ca2f7d7`，`AuthorizationClientTest.java` 为 `0ec0643be8b8eec4852cf3511415cc0240edeb0f07638f19864c7ba5de38ff71`。

使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16`、启用鉴权的 Nacos `2.5.5` 与独立 MySQL `8.4.13` 运行 `./backend/mvnw -f backend/pom.xml verify`。完整 Maven reactor 共 126 项通过，0 项失败、0 项跳过，包含 7 项真实 Nacos 回归和 8 项真实 MySQL 持久化测试。

网关和数据服务通过 `JWT_PUBLIC_KEY_FILE` 读取 X.509 PEM RSA 公钥，分别检查 RS256 签名、签发者 `user-service`、受众 `forcast-system` 和有效期。网关通过 Spring Cloud LoadBalancer 读取 T007 的 Nacos 发现快照。Compose 将数据服务的 `AUTHORIZATION_SERVICE_URL` 设为 `https://user-service:8443`，通过 `AUTHORIZATION_CLIENT_KEY_STORE_FILE`、`AUTHORIZATION_CLIENT_TRUST_STORE_FILE` 和对应的 `AUTHORIZATION_CLIENT_KEY_STORE_PASSWORD`、`AUTHORIZATION_CLIENT_TRUST_STORE_PASSWORD` 注入客户端 PKCS#12 文件及口令。直接启动时将库文件路径传给 `AUTHORIZATION_CLIENT_KEY_STORE` 和 `AUTHORIZATION_CLIENT_TRUST_STORE`。客户端默认连接超时 2 秒，响应读取超时 3 秒。Compose 配置检查通过。

- [x] T020 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-02] [Phase 2] [Size: S] **红灯** 编写来源用途与字段投影的失败测试。以预置来源检查取得、留存、展示的不同许可；输入许可技能和联系信息，断言可存、可展示字段及脱敏片段。
  - 依赖：T004、T005。主要文件：`backend/data-service/src/test/java/com/yt/data/service/SourcePolicyTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SourcePolicyTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-24、AC-25；`plan.md` §2 业务服务内模块与依赖、§4 数据保护。

- [x] T021 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-02] [Phase 2] [Size: M] **绿灯** 在 data_db 建立范围控制行和来源用途，按合成策略分别生成留存与显示投影，提供预置范围和来源种子。
  - 依赖：T020。主要文件：`backend/data-service/src/main/java/com/yt/data/service/SourcePolicy.java`、`backend/data-service/src/main/java/com/yt/data/mapper/SourcePolicyMapper.java`、`backend/data-service/src/main/resources/db/migration/V001__scope_and_source.sql`、`backend/data-service/src/test/resources/fixtures/scopes.sql`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SourcePolicyTest test`。完成判据：超范围来源被拒，存储输入和显示输出都仅含各自许可内容；范围锁目标在上传前存在。来源：`spec.md` AC-24、AC-25；`plan.md` §2 业务服务内模块与依赖、§4 数据保护。

### T020–T021 验证证据

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| AC-24 字段与岗位证据片段 | 合成联系信息进入输出，非法字段白名单未显式失败。 | 许可技能、来源、出处和脱敏片段可核对。薪资留存且不展示，地区未留存时不进入展示，联系信息从两个投影排除，非法白名单显式失败。 |
| AC-25 来源用途与范围控制 | 缺少范围内来源用途或禁止取得时均未拒绝。 | 越权来源被拒，禁止新取得的来源仍可展示获准的既有字段。真实 MySQL 上，第二条连接尝试立即获取同一范围行锁时被拒绝。 |
| `SourcePolicyTest` | 12 项断言失败，0 项执行错误，真实 MySQL 用例未启用。 | 13 项通过，0 项失败、0 项跳过。 |

红绿两次运行使用相同的测试文件，SHA-256 为 `b44d6bf16c415c888ed5f3547a3f7d79c307a9d8557f904a0a5f166b98109b67`。运行环境为 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和 MySQL `8.4.13`。使用空的专用 `data_db`，以 UTF-8 依次应用 `V001__scope_and_source.sql` 和 `scopes.sql`，再通过 `DATA_DB_TEST_URL` 和 `DATA_DB_TEST_PASSWORD` 为测试配置该库。数据服务 `clean verify` 共 30 项通过，0 项失败、0 项跳过。

- [x] T022 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: S] **红灯** 编写 Excel 模板解析的失败测试。检查统一表头、Excel 日期、带偏移时间、文本编号、长整数、空值与坏表头；公式及外部链接只作静态输入。
  - 依赖：T004、T005。主要文件：`backend/data-service/src/test/java/com/yt/data/parse/ExcelImportParserTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ExcelImportParserTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

- [x] T023 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: M] **绿灯** 用 POI 将 .xlsx 转为带逻辑行号的统一导入行，保留原始精度及可定位的模板问题。
  - 依赖：T022。主要文件：`backend/data-service/src/main/java/com/yt/data/parse/ExcelImportParser.java`、`backend/data-service/src/main/java/com/yt/data/parse/ImportRow.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ExcelImportParserTest test`。完成判据：表头为第 1 行，日期和长编号未被改写；模板错误可与 I/O 故障区分。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

- [x] T024 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: S] **红灯** 编写 UTF-8 CSV 模板解析的失败测试。使用与 Excel 相同的数据，覆盖引号内换行、缺表头、精确人数及未知日期。
  - 依赖：T023、T005。主要文件：`backend/data-service/src/test/java/com/yt/data/parse/CsvImportParserTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=CsvImportParserTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

### T022–T024 验证证据

| 任务 | 定向实测 |
| --- | --- |
| T022 红灯 | `ExcelImportParserTest` 的 9 项行为断言全部失败，0 项执行错误。最小签名未返回导入行，也未报告模板问题和读取故障。 |
| T023 绿灯 | 同一份 Excel 测试 9 项通过。单工作表按列名识别统一表头，逻辑行号、空值、Excel 日期、带偏移时间、文本编号和长整数符合断言。公式读取静态表达式，单元格中的原始链接文本原样保留。模板异常与原始 I/O 异常可区分。 |
| T024 红灯 | `CsvImportParserTest` 的 6 项行为断言全部失败，0 项执行错误。实际仍为未实现异常，预期返回与 Excel 一致的导入行，或在表头缺失时返回带行号的模板异常。 |

使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和 MySQL `8.4.13`。同一 Excel 测试源码的 SHA-256 为 `b91bf1a4e0ac0ae21d1bfdef90335197725c586b385f6c1e8bd7c0ac04e741e5`。T023 的数据服务 `clean verify` 为 39 项通过。加入 T024 后再次运行 `verify`，共 45 项，39 项通过，6 项预期失败均来自 `CsvImportParserTest`，0 项执行错误、0 项跳过。

- [x] T025 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: M] **绿灯** 用 Commons CSV 按相同模板生成统一导入行。
  - 依赖：T024。主要文件：`backend/data-service/src/main/java/com/yt/data/parse/CsvImportParser.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=CsvImportParserTest test`。完成判据：双格式规范化字段和逻辑行号一致，引号内换行仅占一个记录。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

- [x] T026 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: S] **红灯** 编写导入行校验的失败测试。用参数化测试覆盖四项必填、链接与出处至少一项、人数正整数或空、零/负数/非整数；定位百行样本三处错误。
  - 依赖：T025。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportRowValidatorTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportRowValidatorTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

- [x] T027 [REQ-02] [AC-02] [AC-18] [ARCH-05] [Phase 2] [Size: M] **绿灯** 实现只依赖统一导入行的字段校验，保留未知值并生成稳定问题码。缺出处使用 MISSING_PROVENANCE，非法字段使用 INVALID_FIELD。
  - 依赖：T026。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportRowValidator.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportRowValidatorTest test`。完成判据：100 行样本恰有三条问题，均有行号、字段、原因；合规空人数及日期保留未知。来源：`spec.md` AC-02、AC-18；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

### T025–T027 验证证据

| 任务 | 定向实测 |
| --- | --- |
| T025 绿灯 | T024 的原 6 项 CSV 契约测试全通过。双格式的普通、精确长整数和百行错误样本产生相同字段及逻辑行号，引号内换行仍占一条记录。 |
| T026 红灯 | 27 项中 23 项断言失败，0 项执行错误，4 项已满足。未实现校验时，非法输入未生成问题，部分空值和人数前导零未规范化。 |
| T027 绿灯 | 同一组校验测试 27 项通过。Excel 与 CSV 百行样本均只有第 8 行缺企业名称、第 45 行人数为非整数、第 92 行缺原始链接和出处，三条问题均匹配字段、原因和稳定问题码。空白人数及发布日期保留未知。 |

`ImportRowValidatorTest` 红绿两次使用同一源码，SHA-256 为 `2f4e65f1daa1efe71337e84c2fcc3a473fdd6dabb10570b3967dbb65b05d4770`。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13` 运行数据服务 `clean verify`，72 项通过，0 项失败、0 项执行错误、0 项跳过。另实测 UTF-8 BOM、引号错误的逻辑行定位、原始 I/O 异常传播及调用方输入流的生命周期。

- [x] T028 [REQ-02] [AC-02] [AC-18] [ARCH-01] [ARCH-03] [Phase 2] [Size: M] **红灯** 编写批次与招聘发布分别持久化的失败测试。在真实 data_db 验证预览头、行、行问题、发布和来源的读写边界及外键关联；空人数和日期往返保持未知。
  - 依赖：T021、T027。主要文件：`backend/data-service/src/test/java/com/yt/data/mapper/ImportBatchMapperTest.java`、`backend/data-service/src/test/resources/application-test.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportBatchMapperTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T029 [REQ-02] [AC-02] [AC-18] [ARCH-01] [ARCH-03] [Phase 2] [Size: M] **绿灯** 建立导入批次、行、招聘发布与来源证据的迁移和 Mapper；使用可精确往返的字段表示。
  - 依赖：T028。主要文件：`backend/data-service/src/main/resources/db/migration/V002__batch_and_publication.sql`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportBatchMapperTest test`。完成判据：单独保存预览后无正式发布，写入正式记录后可按发布和批次追到来源。来源：`spec.md` AC-02、AC-18；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T030 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-24] [AC-25] [ARCH-02] [ARCH-03] [Phase 2] [Size: S] **红灯** 编写上传预览编排的失败测试。先判身份/角色/范围再解析，锁内复核当前权限和来源用途；有效文件 READY，坏表头或无效行 REJECTED，越权拒绝。
  - 依赖：T029、T019。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportPreviewServiceTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportPreviewServiceTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-24、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T031 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-24] [AC-25] [ARCH-02] [ARCH-03] [Phase 2] [Size: M] **绿灯** 按格式分派有界解析并计算原始字节摘要，在 READ COMMITTED 下锁定范围行，保存裁剪后的预览、计数和问题。
  - 依赖：T030。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportPreviewServiceTest test`。完成判据：预览不写正式数据，退回的生效新增和更新数为零；修正文件可产生新批次。来源：`spec.md` AC-02、AC-18、AC-24、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T032 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-03] [Phase 2] [Size: M] **红灯** 编写整批新增提交的失败测试。以真实 MySQL 比较提交前后发布、来源和批次，验证 READY、退回状态、过时修订号以及锁内权限拒绝。
  - 依赖：T031。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportSubmitServiceTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportSubmitServiceTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T033 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-03] [Phase 2] [Size: M] **绿灯** 实现先范围后批次的加锁顺序，并在锁内完成授权和修订校验，在同一本地事务写入全部新增、来源及 COMMITTED 结果。任一非预期数据库错误须退出并回滚整笔事务。
  - 依赖：T032。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportSubmitServiceTest test`。完成判据：仅合格批次整批生效，拒绝或故障时正式记录维持原样。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

### T028–T033 验证证据

| 红绿任务 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T028 → T029 | MySQL 已装载 V001 范围和来源，4 项断言因 Mapper 缺少绑定语句而失败。 | V002 应用后 4 项通过。预览、行问题与正式发布分开存储，跨范围引用被拒，出处可双向查询，空人数和日期及长整数可精确往返。 |
| T030 → T031 | 5 项断言因上传预览入口尚未实现而失败。 | 5 项通过。授权在文件读取前及取得范围锁后检查，SHA-256 与原始文件一致，坏表头和百行三错退回且零生效新增，联系信息从留存投影中排除。 |
| T032 → T033 | MySQL 已生成可提交及退回预览，6 项断言因提交入口尚未实现而失败。 | 6 项通过。两种文件均可原子提交，旧修订号、退回批次、用户越权和来源撤权均不写正式库。同范围同摘要提交返回原已生效批次。第二连接验证范围和批次锁，第二行证据唯一约束故障使本次正式记录、证据和批次关联整笔回滚。 |

三组红灯均为 0 项执行错误、0 项跳过，使用同一组测试复跑绿灯。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`，按顺序装载 `V001__scope_and_source.sql`、`V002__batch_and_publication.sql` 和 `scopes.sql`，通过 `DATA_DB_TEST_URL`、`DATA_DB_TEST_PASSWORD` 配置测试库。数据服务 `clean verify` 共 87 项通过，0 项失败、0 项执行错误、0 项跳过。

- [x] T034 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-06] [Phase 2] [Size: M] **红灯** 编写上传与提交 HTTP 契约的失败测试。用 MockMvc 核对 multipart file 的 201、提交 revision 的 200、400/403/413/415/422、旧修订号 409；请求与错误体均验证字段。
  - 依赖：T033。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportWriteControllerTest.java`、`tests/fixtures/contracts/batch.json`、`tests/fixtures/contracts/issue.json`、`backend/data-service/src/test/resources/application-test.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportWriteControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T035 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-06] [Phase 2] [Size: M] **绿灯** 实现批次创建和提交两个 POST 路由，用 MapStruct 映射批次、计数和错误；仅向有权用户返回 batchId。
  - 依赖：T034。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`、`backend/data-service/src/main/java/com/yt/data/controller/ApiExceptionHandler.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportWriteControllerTest test`。完成判据：共享样例与 Jackson 序列化一致；行错误给稳定问题码，预览结果可由返回的批次 ID 定位。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T036 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-24] [AC-25] [ARCH-06] [Phase 2] [Size: M] **红灯** 编写批次只读契约的失败测试。核对批次列表、详情和 rows 的授权投影、分页 total 与顺序，覆盖非法分页、错误范围 403、范围内不可见与不存在统一 404。
  - 依赖：T035。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportQueryControllerTest.java`、`tests/fixtures/contracts/rows.json`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportQueryControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-24、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义、§2 业务服务内模块与依赖。

- [x] T037 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-24] [AC-25] [ARCH-06] [Phase 2] [Size: M] **绿灯** 实现三个批次 GET 路由。列表先按授权过滤，再排序分页；明细按行号升序返回字段、来源及问题。
  - 依赖：T036。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportQueryController.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportQueryService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportQueryControllerTest test`。完成判据：批次按创建时间及 ID 倒序；受限资源不影响 total，也不泄露批次、行或字段。来源：`spec.md` AC-02、AC-18、AC-24、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义、§2 业务服务内模块与依赖。

### T034–T037 验证证据

| 红绿任务 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T034 → T035 | 11 项 MockMvc 行为断言失败，0 项执行错误。上传和提交路由缺失。补充回归实测不可见批次可因提交返回 422 而被识别。 | 12 项通过。双格式上传 201、字符串修订号提交 200，错误码和 JSON 样例一致。错误回执只附可查询的批次 ID，不可见批次的按 ID 提交与不存在批次统一为 404。 |
| T036 → T037 | 10 项 MockMvc 行为断言失败，0 项执行错误。三个只读路由缺失。 | 10 项通过。授权过滤先于计数及分页，混合批次保留获准行、出处和未知值，按创建时间及 ID 倒序返回批次。错误范围返回 403，受限与不存在资源返回同一 404，非法分页返回 400。每页最多 100 条。 |

按决策 A 先更新 `plan.md` 和 `db-design.md`，再实现诊断归属标记及统一投影。复跑使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`。按顺序应用 `V001__scope_and_source.sql`、`V002__batch_and_publication.sql`、`V002_1__import_row_source_missing.sql` 及 `scopes.sql`，通过 `DATA_DB_TEST_URL` 和 `DATA_DB_TEST_PASSWORD` 配置测试库。数据服务 `clean verify` 共 109 项通过，0 项失败、0 项执行错误、0 项跳过。

- [x] T038 [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25] [ARCH-06] [Phase 2] [Size: M] **红灯** 编写招聘发布只读契约的失败测试。核对发布列表与详情、出处裁剪、精确人数和未知日期，检查页码从 1 起、size 上限及 400/403/404。
  - 依赖：T033、T035。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/PublicationControllerTest.java`、`tests/fixtures/contracts/publication.json`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-24、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T039 [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25] [ARCH-06] [Phase 2] [Size: M] **绿灯** 实现发布列表及按 ID 查询，先过滤授权并按首次生效时间与 ID 倒序分页，映射获准来源。
  - 依赖：T038。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/PublicationController.java`、`backend/data-service/src/main/java/com/yt/data/service/PublicationQueryService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationControllerTest test`。完成判据：只有已生效记录可见；ID、修订号和已知人数按字符串传输，未知人数和日期为 null。来源：`spec.md` AC-02、AC-24、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T040 [REQ-01] [REQ-02] [AC-18] [AC-25] [ARCH-06] [ARCH-09] [Phase 2] [Size: S] **红灯** 编写网关错误透传与请求标识的失败测试。覆盖下游 422 行问题、401、拒绝、网络超时及意外错误，检查网关生成并回传的 requestId。
  - 依赖：T017、T035。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/web/GatewayErrorTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=GatewayErrorTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-18、AC-25；`plan.md` §3 核心 DTO 与错误语义、§4 显式失败。

- [x] T041 [REQ-01] [REQ-02] [AC-18] [AC-25] [ARCH-06] [ARCH-09] [Phase 2] [Size: M] **绿灯** 统一网关错误并传播请求标识，保留下游契约中的状态码、batchId 与 issues。
  - 依赖：T040。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/web/GatewayErrorHandler.java`、`backend/gateway-service/src/main/java/com/yt/gateway/web/RequestIdFilter.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=GatewayErrorTest test`。完成判据：依赖不可用为 503、意外故障为 500，前端能定位请求及获准的问题。来源：`spec.md` AC-18、AC-25；`plan.md` §3 核心 DTO 与错误语义、§4 显式失败。

### T038–T041 验证证据

| 红绿任务 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T038 → T039 | 9 项 MockMvc 行为断言失败，0 项执行错误。招聘发布路由缺失。 | 同组 9 项通过。真实 MySQL 验证列表按可见性计算总数，未生效发布与受限发布不可查询，按首次生效时间和 ID 倒序分页。共享样例验证出处裁剪、字符串 ID 与精确人数、未知人数和日期。 |
| T040 → T041 | 9 项 WebTestClient 行为断言失败，0 项执行错误。下游旧请求标识未经替换，实际响应超时为 504，断连为 500。另一个双向 TLS 用例复现数据服务重生成错误回执标识。 | 同组 9 项通过，双向 TLS 补充用例通过。网关重写请求及响应标识并保留获准的 422 问题和批次 ID，401/403 不回传资源，超时及断连返回 503，意外失败返回 500，写请求仅发送一次。 |

招聘发布响应使用计划的 `PublicationView`，以 M1 首次生效证据归属裁剪业务字段，各条已生效来源证据按当前许可独立投影。网关上游响应超时默认 30 秒，可通过 `GATEWAY_RESPONSE_TIMEOUT` 覆盖；超时测试使用 1 秒验证真实 HTTP 传输。网关生成的 `X-Request-Id` 经数据服务向权限服务传播，并用于对外错误回执。

使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16`、专用 MySQL `8.4.13` 与启用鉴权的 Nacos `2.5.5`。先打包用户与数据服务，再运行 `./backend/mvnw -f backend/pom.xml verify`。三模块共 237 项通过（网关 44、用户服务 74、数据服务 119），0 项失败、0 项执行错误、0 项跳过。

## Phase 3 · M1 · 前端接入与首条端到端链路

- [x] T042 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-06] [Phase 3] [Size: S] **红灯** 编写同源 HTTP Client的失败测试。用 Mock 捕获相对 /api、Bearer、multipart 和 204；注入 401/403/404/409/413/415/422/429/500/503、断网及非 JSON 响应。
  - 依赖：T002、T041、T013。主要文件：`frontend/src/api/http.test.ts`、`frontend/tests/mocks/http.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/api/http.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [x] T043 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-06] [Phase 3] [Size: M] **绿灯** 实现统一 Client，归一 HTTP、网络和解析失败，保留 code、requestId、可见 batchId 与 issues。
  - 依赖：T042。主要文件：`frontend/src/api/http.ts`、`frontend/src/api/types/error.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/api/http.test.ts`。完成判据：FormData 边界由浏览器产生；失败态具有可识别原因，204 不触发 JSON 解析错误。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [x] T044 [REQ-01] [AC-25] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写会话 Service 与 Store的失败测试。以 session.json 验证登录、查询范围、登出、过期和重载；检查浏览器持久存储。断言登录传输模型与会话 Store 对应。
  - 依赖：T043、T013。主要文件：`frontend/src/stores/session.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/session.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T045 [REQ-01] [AC-25] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现 /session 接入和 Pinia 内存会话，退出或 401 后清理令牌与范围。
  - 依赖：T044。主要文件：`frontend/src/services/session.ts`、`frontend/src/stores/session.ts`、`frontend/src/api/types/session.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/session.test.ts`。完成判据：可选择授权范围；刷新后重新认证，浏览器持久存储中无 JWT。来源：`spec.md` AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

### T042–T045 验证证据

| 任务 | 红灯 | 绿灯 |
| --- | --- | --- |
| T042 → T043 | 21 项断言失败，命中尚未实现的请求与错误契约。 | 同组 21 项通过。相对 `/api`、Bearer、两种格式的 FormData 与 204 符合契约。错误保留状态、请求标识和获准批次的逐行问题。断网时提交只发送一次。 |
| T044 → T045 | 先有 15 项断言失败。补充用例复现非 204 登出回执被视为成功，以及晚到的旧查询覆盖新授权范围。 | 17 项通过。覆盖三个会话路由、范围选择与撤权、到期及 401 清理、503 传播、迟到响应和持久存储检查。重载由新的 Pinia 实例模拟。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 38 项通过，`typecheck` 与 `build` 均成功。浏览器端到端验收见 T060。

- [x] T046 [REQ-02] [AC-02] [AC-18] [ARCH-06] [Phase 3] [Size: S] **红灯** 编写批次传输与模型转换的失败测试。共读 batch、rows、issue 样例，断言上传/提交参数和批次列表、详情、行分页映射；保留字符串修订号及逐行问题。
  - 依赖：T043、T037。主要文件：`frontend/src/services/imports.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/imports.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [x] T047 [REQ-02] [AC-02] [AC-18] [ARCH-06] [Phase 3] [Size: M] **绿灯** 实现 M1 批次 Service 和 TypeScript DTO，将获准响应转换成页面模型。
  - 依赖：T046。主要文件：`frontend/src/services/imports.ts`、`frontend/src/api/types/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/imports.test.ts`。完成判据：分页和范围参数正确，退回错误可关联批次，未知值与请求失败可区分。来源：`spec.md` AC-02、AC-18；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [x] T048 [REQ-02] [AC-02] [AC-24] [ARCH-06] [Phase 3] [Size: S] **红灯** 编写发布查询模型转换的失败测试。共读 publication.json，验证列表/详情、获准出处、带偏移时间、null 和超出 JS 安全整数的人数。
  - 依赖：T043、T039。主要文件：`frontend/src/services/publications.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/publications.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-24；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [x] T049 [REQ-02] [AC-02] [AC-24] [ARCH-06] [Phase 3] [Size: M] **绿灯** 实现发布分页及详情 Service，按传输类型保存精确人数和日期。
  - 依赖：T048。主要文件：`frontend/src/services/publications.ts`、`frontend/src/api/types/publications.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/publications.test.ts`。完成判据：人数无精度损失，空值保留，裁剪后的来源按原响应传递。来源：`spec.md` AC-02、AC-24；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

### T046–T049 验证证据

| 任务 | 红灯 | 绿灯 |
| --- | --- | --- |
| T046 → T047 | 15 项断言失败，出现未实现错误，上传、提交、查询和错误断言均未满足。 | 同组 15 项通过。验证 Excel 和 CSV 文件参数、授权范围与分页、批次详情、超出 JS 安全整数的字符串修订号，以及 422 的可查询批次和逐行问题。合法空页、409、503 和无效响应可区分。 |
| T048 → T049 | 8 项断言失败，出现未实现错误，发布查询及模型转换断言均未满足。 | 同组 8 项通过。保留服务端顺序、获准出处、取得时间偏移、精确人数及显式 `null`。省略字段保持省略，404、503 和无效响应显式失败。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 61 项通过，`typecheck` 与 `build` 均成功。浏览器端到端验收见 T060。

- [x] T050 [REQ-02] [AC-02] [AC-18] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写 M1 导入状态流的失败测试。用 Mock 驱动上传、批次列表/详情与行加载、提交成功或退回，以及切换授权范围；断言批次 ID 和 revision 来自响应。
  - 依赖：T047、T045。主要文件：`frontend/src/stores/imports.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/imports.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T051 [REQ-02] [AC-02] [AC-18] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现导入 Store 的范围、请求状态、批次定位及服务端结果同步。
  - 依赖：T050。主要文件：`frontend/src/stores/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/imports.test.ts`。完成判据：成功和失败可区分；切换范围后不展示前一范围数据；文件与预览不进入持久存储。来源：`spec.md` AC-02、AC-18；`plan.md` §3 页面与状态、§5 分层测试策略。

### T050–T051 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 初始 17 项断言失败，命中未实现的上传、查询、提交和范围隔离行为。补测复现 4 项失败，403 或 404 后仍留有已不可见的结果。 | 22 项通过。使用服务端批次 ID、字符串修订号和终态计数。422 保留获准的批次定位和行问题，可重新查询退回结果。切换范围后立即清除数据与错误，迟到响应及旧 JWT 的 401 不影响新上下文。文件及预览未写入浏览器持久存储。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 83 项通过，`typecheck` 与 `build` 均成功。浏览器端到端验收见 T060。

- [x] T052 [REQ-01] [AC-25] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写登录页及会话导航的失败测试。用 Vue Test Utils 验证有效/无效凭据、受保护路由、过期反馈与登录后返回原批次；覆盖非站内返回地址。
  - 依赖：T045。主要文件：`frontend/src/pages/LoginPage.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/LoginPage.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T053 [REQ-01] [AC-25] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现 /login、范围选择和只接受站内路径的路由守卫。
  - 依赖：T052。主要文件：`frontend/src/pages/LoginPage.vue`、`frontend/src/router/index.ts`、`frontend/src/App.vue`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/LoginPage.test.ts`。完成判据：授权用户可进入选定范围，过期会话能重新登录并找回可访问页面。来源：`spec.md` AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

### T052–T053 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 18 项断言失败。入口未进入登录页，受保护路径直接加载，凭据表单、范围选择及过期返回行为缺失。 | 同组 18 项通过。401 凭据错误和 503 可区分，未登录只保留站内返回路径。JWT 到期或失效时回到登录页。重新登录后按最新授权范围复核目标，保留原批次的查询参数及锚点。站外地址、非导航路由和多个返回参数被拒绝。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 101 项通过，`typecheck` 和 `build` 均成功。Chromium 使用生产构建和合成会话回执，验证深链接、到期后返回原批次、拒绝站外地址及授权范围选择。业务页面联调及浏览器端到端验收见 T055、T057、T059 和 T060。

- [x] T054 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写批次列表与上传交互的失败测试。检查空列表、加载、失败重试、权限不足、双格式上传成功及 422 携 batchId 的跳转。
  - 依赖：T053、T051。主要文件：`frontend/src/pages/ImportListPage.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/ImportListPage.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T055 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现范围内批次列表路由、分页及文件上传，按返回的批次 ID 打开预览或退回结果。
  - 依赖：T054。主要文件：`frontend/src/pages/ImportListPage.vue`、`frontend/src/router/index.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/ImportListPage.test.ts`。完成判据：用户能区分请求失败与空列表，获准的退回批次可查看行错误。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

### T054–T055 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 10 项断言失败。批次路由仅显示标题，加载、分页、重试、权限反馈和上传交互缺失。 | 10 项通过。列表区分加载、空页、503 和 403，按服务端总数分页并保留页码。Excel 和 CSV 只发送一次。422 带批次 ID 时进入获准批次并显示回执行问题，缺少批次 ID 时在原列表显示问题。切换范围后旧响应无效。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 111 项通过，`typecheck` 和 `build` 均成功。Chromium 使用生产构建、共享合成文件和模拟网关回执，验证浏览器生成的 multipart 边界、Excel 和 CSV 上传、422 跳转、503 重试、分页及窄屏布局。批次详情的服务端行分页与提交见 T056–T057。

- [x] T056 [REQ-02] [AC-02] [AC-18] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写预览和提交结果交互的失败测试。覆盖 READY 预览、分页行、显式提交、终态计数及三类行错误定位，断言同一请求进行中禁用重复操作。
  - 依赖：T055、T051。主要文件：`frontend/src/pages/ImportBatchPage.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/ImportBatchPage.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-18；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T057 [REQ-02] [AC-02] [AC-18] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现批次详情路由，展示批次状态、获准字段、逐行问题和整批提交结果。
  - 依赖：T056。主要文件：`frontend/src/pages/ImportBatchPage.vue`、`frontend/src/router/index.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/ImportBatchPage.test.ts`。完成判据：可从退回结果定位行号、字段及原因，提交成功后显示服务端终态与生效数。来源：`spec.md` AC-02、AC-18；`plan.md` §3 页面与状态、§5 分层测试策略。

### T056–T057 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 10 项断言失败。批次路由只显示详情标题或上传回执，未加载批次头和行明细，缺少分页、提交及结果反馈。 | 同组 10 项通过。READY 预览显示获准字段和出处，未知值及精确人数保留。提交只发送服务端字符串修订号，请求期间禁止重复操作，成功后显示 COMMITTED 和服务端计数。422 后重查获准批次和行明细，第 8、45、92 行显示字段和原因，退回批次的生效新增与更新数均为零。409 可刷新批次，行加载失败可重试，404 不请求批次行。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 121 项通过，`typecheck` 和 `build` 均成功。Chromium 使用生产构建和模拟网关回执，验证窄屏 READY 预览、单次提交、终态计数，以及跨第 1、3、5 页定位三类行问题。真实网关联调与落库验收见 T060。

- [x] T058 [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25] [ARCH-07] [Phase 3] [Size: S] **红灯** 编写发布列表及详情展示的失败测试。覆盖分页、选中发布核对出处、未知人数/日期、缺权限、空态及故障。
  - 依赖：T053、T049。主要文件：`frontend/src/pages/PublicationsPage.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/PublicationsPage.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-24、AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

- [x] T059 [REQ-01] [REQ-02] [AC-02] [AC-24] [AC-25] [ARCH-07] [Phase 3] [Size: M] **绿灯** 实现授权范围内招聘发布页面和详情视图，分别展示业务值、未知提示和请求失败。
  - 依赖：T058。主要文件：`frontend/src/pages/PublicationsPage.vue`、`frontend/src/router/index.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/PublicationsPage.test.ts`。完成判据：可核对来源、取得时间和出处；空人数、空日期显示“未知”。来源：`spec.md` AC-02、AC-24、AC-25；`plan.md` §3 页面与状态、§5 分层测试策略。

### T058–T059 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 11 项行为断言失败。占位路由只展示标题，缺少发布分页、详情、空态和请求失败反馈。 | 同组 11 项通过。服务端顺序和分页保留，已知人数保留字符串精度，`null` 人数及日期显示为“未知”，省略的字段不显示。详情可核对获准的来源渠道、取得时间、出处及脱敏岗位证据片段。403 隐藏记录，404 丢弃不可查看的发布，503 和网络故障可重试，翻页后忽略旧详情回执。 |

使用 Node `24.22.3` 和 pnpm `12.22.0`。前端全量 Vitest 共 132 项通过，`typecheck` 和 `build` 成功。

- [x] T060 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [ARCH-10] [Phase 3] [Size: M] **出口** 执行 M1 浏览器验收，从同源入口登录，分别重置两库和授权，以 Excel、CSV 完成上传、预览、提交、批次与发布查询，并验证未授权上传和查询。
  - 依赖：T057、T059、T041、T003。主要文件：`frontend/tests/e2e/manual-import.spec.ts`。
  - 验证：经 Nginx 同源入口运行 Playwright 的 manual-import.spec.ts，对照两次业务结果及正式库前后快照。另经 Vite 前端地址登录并请求批次，确认两种入口的 `/api` 均到达网关。完成判据：两格式有效结果、出处和未知值一致；100 行中精确指出三条错误且零写入；拒绝操作未披露记录。来源：`spec.md` AC-02、AC-18、AC-25；`plan.md` §3 前后端联动验证约束、§6 M1 网关登录与等价新增。

### T060 验证证据

使用 Playwright `1.65.1` 的 Chromium 经 Nginx HTTPS 访问生产构建，经 Vite 同源代理复验登录和批次。真实网关、用户和数据服务运行在 Java 8，基础设施为 Nacos `2.5.5`、Redis 7 和 MySQL `8.4.13`（InnoDB）。Compose 配置检查、`nginx -t` 和双库账号权限核对通过。Playwright 共 1 项通过，覆盖下列步骤。

| 验收 | 实测 |
| --- | --- |
| AC-02 双格式等价 | Excel 和 CSV 分别清空两个业务库的数据并重置授权。预览各拟新增 2 条，此时正式表为空。提交后各生效 2 条，批次决策、招聘发布、取得时间和出处一致，留空人数及原始发布日期均显示“未知”。 |
| AC-18 整批退回 | 两种 100 行样本均返回 422，页面逐项定位第 8、45、92 行的字段和原因，生效新增、更新均为 0。两张正式表的退回前后快照逐值相同。 |
| AC-25 授权边界 | 同范围教师和其他范围数据分析员上传、查询列表与详情均返回 403，错误未附批次 ID、行问题或受限记录。 |
| Vite 同源复验 | Vite 入口登录成功，携带 Bearer JWT 查询已生效批次。Nginx 与 Vite 的公开请求均获得网关请求标识，Nginx 对内部授权路径返回 404。 |

复跑时以独立的 `forcast-m1-*` Compose 项目启动上述环境，按 T009 和 T034–T037 的顺序向空库应用迁移。设置 `M1_COMPOSE_PROJECT`、`PLAYWRIGHT_BASE_URL`（本机 Nginx HTTPS）、`M1_VITE_URL`（本机 Vite HTTP），以及 T005 清单中的三个合成账号密码及相应带 `{bcrypt}` 前缀的 `*_PASSWORD_HASH`。Vite 通过 `GATEWAY_URL` 指向同一网关的回环地址。用例会重置所选 Compose 项目的两个业务库数据。

```bash
pnpm --dir frontend exec playwright test tests/e2e/manual-import.spec.ts
```

## Phase 4 · M2 · 发布识别、字段核验与整批结果

- [x] T061 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-10] [Phase 4] [Size: S] **样本** 基于逐案逻辑数据为各案独立生成可上传的 Excel 和 UTF-8 CSV；样例含同文件原字节、跨文件跳过、同名不同发布、补录、未核验与同批冲突。
  - 依赖：T060。主要文件：`tests/fixtures/imports/review-cases.json`、`tests/fixtures/imports/review-cases.xlsx`、`tests/fixtures/imports/review-cases.csv`、`backend/data-service/src/test/java/com/yt/data/parse/ImportCaseFiles.java`。
  - 验证：逐案读取两格式并比较逻辑行；重提时复用原文件字节，跨文件用例校验摘要不同。完成判据：两个示例文件可复核；其余各案可分别按格式生成，既有发布、预期行决策和正式库前后值可核对。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §1 Spec 审查 B3、§5 表格驱动设计示例。

- [x] T062 [REQ-02] [AC-19] [AC-20] [ARCH-05] [Phase 4] [Size: S] **红灯** 编写发布识别与警告的失败测试。参数化核对同来源编号、相同原始链接、有出处但无可靠标识、同名不同标识；合成编号和链接仅去两端空白，保留大小写和查询参数。
  - 依赖：T061。主要文件：`backend/data-service/src/test/java/com/yt/data/service/PublicationMatcherTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationMatcherTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-20；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

- [x] T063 [REQ-02] [AC-19] [AC-20] [ARCH-05] [Phase 4] [Size: M] **绿灯** 实现可靠标识匹配及同名候选提示，以稳定警告码区分疑似重复和缺可靠标识。
  - 依赖：T062。主要文件：`backend/data-service/src/main/java/com/yt/data/service/PublicationMatcher.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationMatcherTest test`。完成判据：不同标识的同名发布分别保留；缺标识有出处可新增；已确认同次发布可进入内容比较。来源：`spec.md` AC-19、AC-20；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例。

### T061 验证证据

`review-cases.json` 记录 8 个独立用例、预置发布、批次与行的预期结果以及正式发布前后值。仓库中的 `review-cases.xlsx` 和 `review-cases.csv` 是 AC-20 的三行上传示例。`ImportCaseFiles` 按用例和格式生成独立文件，重复上传引用同一份原始字节。`ImportCaseFilesTest` 共 12 项通过，使用生产解析器核对每案的字段值和逻辑行号，确认另一文件保留业务内容及可靠标识且 SHA-256 不同。

### T062–T063 验证证据

| 红灯 | 绿灯 |
| --- | --- |
| 14 项中 6 项行为断言失败，0 项执行错误、0 项跳过。最小可编译实现缺少同来源编号及原始链接命中、同名候选及缺可靠标识提示。 | 同组 14 项全部通过。编号按来源匹配，链接可跨来源匹配，两者均限于同一授权范围。比较只去首尾空白，保留大小写、内部空白和链接查询参数。同名候选不建立发布身份，缺标识与疑似重复使用各自的稳定警告码。 |

两次运行的 `PublicationMatcherTest.java` SHA-256 均为 `6e98767415433fdb3adeec4844db23012d44ea8741706da0134727297caae647`。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13` 运行数据服务 `clean verify`，共 145 项通过，0 项失败、0 项执行错误、0 项跳过。发布识别接入预览编排由 T071 完成。

- [x] T064 [REQ-02] [AC-26] [AC-19] [ARCH-05] [Phase 4] [Size: S] **红灯** 编写同批及双标识冲突的失败测试。断言同批同标识、人数 3 与 5 时标出两行和人数；两个标识分别命中不同已有发布时定位对应标识并提示核对源文件。
  - 依赖：T063。主要文件：`backend/data-service/src/test/java/com/yt/data/service/PublicationConflictTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationConflictTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-26、AC-19；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例、§1 Spec 审查 B3。

- [x] T065 [REQ-02] [AC-26] [AC-19] [ARCH-05] [Phase 4] [Size: M] **绿灯** 在预览决策前检测同批内容冲突和双标识归属冲突，返回受控行问题。
  - 依赖：T064。主要文件：`backend/data-service/src/main/java/com/yt/data/service/PublicationConflict.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationConflictTest test`。完成判据：两类冲突均阻断整批，两个已有发布及其身份归属保持原样。来源：`spec.md` AC-26、AC-19；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例、§1 Spec 审查 B3。

- [x] T066 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-05] [Phase 4] [Size: S] **红灯** 编写逐字段差异判定的失败测试。输入人数 3→5、原有学历本次为空、旧空新有、既有值相同及只变更来源；检查 SKIP 或逐项差异。
  - 依赖：T063。主要文件：`backend/data-service/src/test/java/com/yt/data/service/PublicationChangesTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationChangesTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例、§1 Spec 审查 B3。

- [x] T067 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-05] [Phase 4] [Size: M] **绿灯** 从获准的非空业务字段计算更新集合，分离来源证据与业务内容。
  - 依赖：T066。主要文件：`backend/data-service/src/main/java/com/yt/data/service/PublicationChanges.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationChangesTest test`。完成判据：新空白保留旧值，旧空新有也须核验；同业务内容为 SKIP。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §2 状态流转与不变量、§5 表格驱动设计示例、§1 Spec 审查 B3。

- [x] T068 [REQ-02] [AC-19] [AC-20] [AC-23] [ARCH-03] [Phase 4] [Size: S] **红灯** 编写可靠标识和候选查询的失败测试。用真实 MySQL 验证同一授权范围内编号/链接唯一、不同范围隔离、同名候选集合及版本读取。
  - 依赖：T063。主要文件：`backend/data-service/src/test/java/com/yt/data/mapper/PublicationIdentityMapperTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationIdentityMapperTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-20、AC-23；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T069 [REQ-02] [AC-19] [AC-20] [AC-23] [ARCH-03] [Phase 4] [Size: M] **绿灯** 建立可靠身份唯一约束及版本、候选查询，把获准标识关系绑定到已确认的发布。
  - 依赖：T068。主要文件：`backend/data-service/src/main/resources/db/migration/V003__publication_identity.sql`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationIdentityMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PublicationIdentityMapperTest test`。完成判据：两个标识可指向同一发布；库约束阻止一个范围内的相同可靠标识重复归属。来源：`spec.md` AC-19、AC-20、AC-23；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T070 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-02] [ARCH-05] [Phase 4] [Size: M] **红灯** 编写重复与差异预览编排的失败测试。对既有数据检查 INSERT/UPDATE/SKIP、警告、差异、双标识冲突；断言快照包含标识命中和未命中、发布版本、同名候选集合。
  - 依赖：T065、T067、T069。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ReviewPreviewTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ReviewPreviewTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §2 事务与并发、§5 当前验收逐项映射、§2 状态流转与不变量。

- [x] T071 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-02] [ARCH-05] [Phase 4] [Size: M] **绿灯** 在范围锁内读取已有发布，接入识别、比较和冲突规则，持久化授权投影、快照、待核验差异及批次状态。
  - 依赖：T070。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`、`backend/data-service/src/main/resources/db/migration/V004__preview_changes.sql`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ReviewPreviewTest test`。完成判据：预览可恢复；待核验为 REVIEW_REQUIRED，冲突为 REJECTED，发布及身份无提前写入。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §2 事务与并发、§5 当前验收逐项映射、§2 状态流转与不变量。

### T064–T071 验证证据

| 任务 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T064–T065 冲突 | 4 项中 4 项行为断言失败。 | 4 项通过。同批共享可靠标识的行传递归组，人数冲突定位两行，双标识归属冲突定位两种标识并提示核对源文件。 |
| T066–T067 字段差异 | 5 项中 3 项行为断言失败。 | 5 项通过。留空的学历保留旧值，旧空新有产生待核验差异，相同业务内容及只变更来源均为 `SKIP`，长整数保留原精度。 |
| T068–T069 标识持久化 | 真实 MySQL 上 4 项中 4 项行为断言失败。 | 4 项通过。两种标识各自在同范围内唯一，跨范围隔离。外键拒绝其他发布或范围的证据，候选查询返回记录版本。 |
| T070–T071 预览编排 | 真实 MySQL 上 7 项中 7 项行为断言失败。 | 同组 7 项通过，另补充 3 项回归。Excel 和 CSV 均可核对 `INSERT`、`UPDATE`、`SKIP`、命中与未命中、版本、同名候选及待核验差异。冲突退回时正式发布和标识保持原样。补充验证完整标识不符、旧空新有及旧来源撤权后的恢复。 |

所有红灯均为业务断言失败，0 项执行错误、0 项跳过。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`（InnoDB），依次应用既有迁移、`V003__publication_identity.sql` 和 `V004__preview_changes.sql` 后执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，168 项通过，0 项失败、0 项跳过。预览兼容 M1 已生效但尚未登记可靠标识的来源证据。后续成功文件复用、字段核验及带 `UPDATE` 或 `SKIP` 的整批提交分别由 T072–T077 完成。

- [x] T072 [REQ-01] [REQ-02] [AC-19] [AC-25] [ARCH-03] [Phase 4] [Size: M] **红灯** 编写成功文件的幂等复用的失败测试。在真实 MySQL 对同范围同字节进行串行重传、重提；另测不同范围、前次退回和先撤权后重提。
  - 依赖：T071。主要文件：`backend/data-service/src/test/java/com/yt/data/service/SuccessfulImportTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SuccessfulImportTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T073 [REQ-01] [REQ-02] [AC-19] [AC-25] [ARCH-03] [Phase 4] [Size: M] **绿灯** 以范围 ID 和原始字节 SHA-256 建唯一成功键，在锁内完成当次授权后优先查询；仅随正式提交事务写入成功键。
  - 依赖：T072。主要文件：`backend/data-service/src/main/resources/db/migration/V005__successful_import.sql`、`backend/data-service/src/main/java/com/yt/data/mapper/SuccessfulImportMapper.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SuccessfulImportTest test`。完成判据：重试返回原已生效批次，无第二次生效；拒绝或回滚不会占用成功键。来源：`spec.md` AC-19、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T074 [REQ-01] [REQ-02] [AC-21] [AC-22] [AC-25] [ARCH-03] [Phase 4] [Size: M] **红灯** 编写字段核验集合替换的失败测试。覆盖部分保存、补齐、撤回、空依据、不可见差异、绑定错误和两页面旧修订号；Clock 固定核验时间。
  - 依赖：T071。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ConfirmationServiceTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConfirmationServiceTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-21、AC-22、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T075 [REQ-01] [REQ-02] [AC-21] [AC-22] [AC-25] [ARCH-03] [Phase 4] [Size: M] **绿灯** 实现范围锁后批次锁，校验当前权限、状态及 revision，把依据绑定至批次版本、行及字段，由服务端记录主体和时间并递增修订号。
  - 依赖：T074。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ConfirmationService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ConfirmationMapper.java`、`backend/data-service/src/main/resources/db/migration/V006__confirmations.sql`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConfirmationServiceTest test`。完成判据：保存后返回新 revision，部分/撤回为 REVIEW_REQUIRED，全量为 READY；旧页面和越权写入均无副作用。来源：`spec.md` AC-21、AC-22、AC-25；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T076 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-03] [Phase 4] [Size: M] **红灯** 编写核验后的整批提交的失败测试。真实库混排新增、跳过和更新；另测新增与未核验行同批、双标识冲突、空白学历、旧空新有及采自另一来源的同一发布。
  - 依赖：T075、T073。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ReviewedSubmitTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ReviewedSubmitTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T077 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-03] [Phase 4] [Size: M] **绿灯** 在锁内检查全部核验，先形成整批决策，再一次写入已核验字段、来源、获准标识关系、版本、依据与结果。
  - 依赖：T076。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationMapper.java`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationIdentityMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ReviewedSubmitTest test`。完成判据：成功可追到每项变更依据；SKIP 保留批次来源且不改业务值；有未核验项则记录行和字段并零生效。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T078 [REQ-01] [REQ-02] [AC-21] [AC-22] [AC-25] [ARCH-06] [Phase 4] [Size: S] **红灯** 编写核验 HTTP 契约的失败测试。验证 PUT confirmations 的 revision、行/字段/basis 集合；覆盖部分/全部成功、非法主体/时间/拟写入值、无权限、404、409、422。
  - 依赖：T075、T077。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ConfirmationControllerTest.java`、`tests/fixtures/contracts/confirmations.json`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConfirmationControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-21、AC-22、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T079 [REQ-01] [REQ-02] [AC-21] [AC-22] [AC-25] [ARCH-06] [Phase 4] [Size: M] **绿灯** 实现核验集合替换路由和结果映射，批次行返回获准的旧值、拟更新值、核验人、时间及依据。
  - 依赖：T078。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ConfirmationController.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConfirmationControllerTest test`。完成判据：客户端只能提交指定字段；核验数据按授权查阅，旧修订号返回 BATCH_REVISION_CONFLICT。来源：`spec.md` AC-21、AC-22、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T080 [REQ-02] [AC-19] [AC-22] [AC-26] [ARCH-06] [Phase 4] [Size: S] **红灯** 编写重复提交和业务退回 HTTP 契约的失败测试。覆盖再次上传 200 原结果、新预览 201、submit 重试 200、未核验及冲突 422，核对行级码、终态计数与可见 batchId。 比对同一批次的行分页中获准的核验依据及警告。
  - 依赖：T073、T077、T079。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportDecisionContractTest.java`、`tests/fixtures/contracts/review-result.json`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportDecisionContractTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-22、AC-26；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T081 [REQ-02] [AC-19] [AC-22] [AC-26] [ARCH-06] [Phase 4] [Size: M] **绿灯** 接入原批次复用和业务退回状态，映射稳定的 UNCONFIRMED_UPDATE 与 DUPLICATE_CONTENT_CONFLICT。
  - 依赖：T080。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java`、`backend/data-service/src/main/java/com/yt/data/controller/ApiExceptionHandler.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportDecisionContractTest test`。完成判据：HTTP 状态、批次 ID、计数与行问题匹配共享样例；退回的生效新增与更新均为零。来源：`spec.md` AC-19、AC-22、AC-26；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

### T072–T081 验证证据

| 任务 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T072–T073 成功文件 | 4 项中 2 项断言失败，双格式重传得到新批次。 | 4 项通过。同范围同字节重传及重提返回原批次，跨范围可独立提交，退回及撤权不产生新成功键。迁移回填验证显示，既有待提交、退回、已生效三个样本中只有已生效批次登记。 |
| T074–T075 字段核验 | 6 项行为断言失败，核验集合没有保存或拒绝。 | 6 项通过。部分、补齐、撤回正确切换状态和修订号，固定时钟核对服务端核验时间。空依据、无效绑定、旧页面和撤权均无副作用。 |
| T076–T077 整批提交 | 7 项中 6 项断言失败，已核验更新和跳过仍被旧提交逻辑拒绝，未核验提交没有存储退回。 | 7 项通过。双格式混合提交增、跳、改，核验字段与出处、来源、标识和成功键同事务生效。未核验和双标识冲突不产生正式写入，已核验字段不会覆盖变化后的正式版本。部分正式写入后故障的回归也确认成功键未落库。 |
| T078–T079 核验 HTTP | 5 项中 5 项契约断言失败。 | 同组 5 项通过，另补充 1 项撤权后的投影测试。PUT 拒绝客户端指定核验人、时间和拟更新值，差异及依据依当前来源权限展示。 |
| T080–T081 提交回执 | 4 项中 2 项断言失败，未核验回执为 200，冲突回执缺少获准行问题。 | 4 项通过。新预览 201，原成功结果 200，业务退回 422，回执和分页使用共享样例中的行级码、计数、批次标识、获准核验依据及警告。 |

红灯均无执行错误、无跳过。使用真实 JDK 8、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`（InnoDB），在既有迁移后应用 `V005__successful_import.sql` 和 `V006__confirmations.sql`，执行数据服务 `clean verify` 共 195 项通过，0 失败、0 错误、0 跳过。网关 `GatewayErrorTest` 9 项通过。完整快照过期的终态和 HTTP 回执仍依 T089–T092 验收。

## Phase 5 · M2 · 核验交互与端到端验收（旧排期，见[新版 M2 待办](#新版-m2-待办)）

- 旧版待办摘录 T082 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [ARCH-06] [Phase 5] [Size: S] **红灯** 编写字段核验及退回结果转换的失败测试。共读 confirmations、review-result 样例；核对 PUT 完整替换、POST 仅 revision、两个警告码、行级问题、旧/新值精度。
  - 依赖：T081。主要文件：`frontend/src/services/review.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-21、AC-22、AC-26；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- 旧版待办摘录 T083 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [ARCH-06] [Phase 5] [Size: M] **绿灯** 扩展批次 Service，接入核验提交及原结果复用，保留旧/拟值与可见依据。
  - 依赖：T082。主要文件：`frontend/src/services/imports.ts`、`frontend/src/api/types/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：请求不含拟写入值、核验人及时间；返回原批次和新预览可区分。来源：`spec.md` AC-19、AC-21、AC-22、AC-26；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- 旧版待办摘录 T084 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-07] [Phase 5] [Size: S] **红灯** 编写批次核验状态切换的失败测试。模拟保存部分、补齐、撤回、旧页面 409、提交 422 和重新上传命中已生效文件。
  - 依赖：T083。主要文件：`frontend/src/stores/review.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- 旧版待办摘录 T085 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-07] [Phase 5] [Size: M] **绿灯** 通过导入 Store 替换核验集合，采用服务端最新 revision 和状态，区分刷新当前批次和查看原结果。
  - 依赖：T084。主要文件：`frontend/src/stores/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：失败不会将未保存依据标成已确认，过时页面可刷新；已生效文件展示原批次。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- 旧版待办摘录 T086 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-07] [Phase 5] [Size: S] **红灯** 编写逐字段核验交互的失败测试。覆盖只读原出处、旧/拟值、输入依据、部分保存/撤回、阻断问题与可继续的重复提示；同批冲突展示所有关联行。
  - 依赖：T085。主要文件：`frontend/src/components/FieldConfirmations.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-20、AC-21、AC-22、AC-26；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- 旧版待办摘录 T087 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-07] [Phase 5] [Size: M] **绿灯** 在批次详情接入差异分页、逐字段核验和整批提交反馈，展示获准的核验人、时间及依据。
  - 依赖：T086。主要文件：`frontend/src/components/FieldConfirmations.vue`、`frontend/src/pages/ImportBatchPage.vue`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：分析员可核对原始出处并完成核验，提交退回可定位行和字段，未知与空白旧值呈现正确。来源：`spec.md` AC-20、AC-21、AC-22、AC-26；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- 旧版待办摘录 T088 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-10] [Phase 5] [Size: M] **出口** 执行 M2 浏览器验收，分别上传两格式的逐案样本，走通重提原文件、另一文件跳过、两类警告、核验更新和两种业务退回。
  - 依赖：T087。主要文件：`frontend/tests/e2e/review-import.spec.ts`。
  - 验证：运行 Playwright 的 review-import.spec.ts，对照批次 ID、正式记录、标识归属和可查询依据；每案每种格式重置。完成判据：五项 AC 均通过；另有旧空新有须核验、双标识分指两条既有发布须退回的 B3 证据。来源：`spec.md` AC-19、AC-20、AC-21、AC-22、AC-26；`plan.md` §1 Spec 审查 B3、§6 M2 重复识别与字段核验。

## Phase 6 · M3 · 并发、权限变更与故障验证

- [x] T089 [REQ-02] [AC-23] [ARCH-03] [Phase 6] [Size: M] **红灯** 编写提交时快照过期的失败测试。以真实 MySQL 双连接和同步点改变已命中发布、使原未命中标识命中、改变身份关联或候选集合；另测无关变化及单纯旧页面。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/service/PreviewStaleTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PreviewStaleTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-23；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T090 [REQ-02] [AC-23] [ARCH-03] [Phase 6] [Size: M] **绿灯** 在提交范围锁内重查版本、候选集合及命中/未命中结果，快照变化时持久化退回，在事务完成后对外反馈。
  - 依赖：T089。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/PublicationIdentityMapper.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PreviewStaleTest test`。完成判据：真实变化返回 409 PREVIEW_STALE，既有并发结果保留；旧 revision 仅触发可刷新的 BATCH_REVISION_CONFLICT。来源：`spec.md` AC-23；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T091 [REQ-01] [REQ-02] [AC-23] [AC-25] [ARCH-06] [Phase 6] [Size: S] **红灯** 编写提交冲突的 HTTP 契约的失败测试。通过 submit 提交旧修订与真实过期预览，验证两个 409 的 code、requestId、可见 batchId，并在事务结束后 GET 批次。
  - 依赖：T090。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/PreviewConflictControllerTest.java`、`tests/fixtures/contracts/preview-stale.json`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PreviewConflictControllerTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-23、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

- [x] T092 [REQ-01] [REQ-02] [AC-23] [AC-25] [ARCH-06] [Phase 6] [Size: M] **绿灯** 映射 PREVIEW_STALE 与 BATCH_REVISION_CONFLICT，并按获准范围返回刷新或重新预览所需的信息。
  - 依赖：T091。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java`、`backend/data-service/src/main/java/com/yt/data/controller/ApiExceptionHandler.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=PreviewConflictControllerTest test`。完成判据：真实过期可查询 REJECTED，旧页面可刷新原批次，未授权调用无法取得批次标识。来源：`spec.md` AC-23、AC-25；`plan.md` §3 REST 路由、核心 DTO 与错误语义。

### T089–T092 验证证据

按本次排期暂缓 Phase 5（含 T088），独立执行 Phase 6 的后端验收。使用实际 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`（InnoDB），装载已有迁移及合成范围。两个红绿灯测试文件分别保持一致。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T089–T090 `PreviewStaleTest` | 8 项中 6 项断言失败。3 种相关变化返回冲突后批次仍为 `READY`，单个标识新增命中同一发布、候选集合变化和旧版空快照仍能提交。 | 8 项通过。相关变化或无法复查的旧版空快照均整批退回，已生效数据保留。无关变化仍可提交，旧修订号可刷新继续核对。 |
| T091–T092 `PreviewConflictControllerTest` | 4 项中 2 项断言失败。真实过期返回通用 `CONFLICT`，旧修订冲突缺少可见批次 ID。 | 4 项通过。两个 409 与共享样例一致，保留请求 ID 与可见批次 ID。过期结果可查询，403 和 404 均保护批次标识与存在性。 |

两组红灯均为 0 项执行错误、0 项跳过。数据服务 `clean verify` 共 207 项通过，网关 `GatewayErrorTest` 9 项通过，前端 HTTP Client 与导入 Service 回归共 37 项通过，前端类型检查通过。

- [x] T093 [REQ-02] [AC-23] [ARCH-06] [ARCH-07] [Phase 6] [Size: S] **红灯** 编写区分两类 409 的页面操作的失败测试。用同一 HTTP 状态、不同 code 模拟已退回的过期预览与仍可核对的旧页面，断言可执行的后续操作。 Mock 读取共享的 preview-stale.json。
  - 依赖：T092。主要文件：`frontend/src/pages/PreviewConflict.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/PreviewConflict.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-23；`plan.md` §3 核心 DTO 与错误语义、页面与状态。

- [x] T094 [REQ-02] [AC-23] [ARCH-06] [ARCH-07] [Phase 6] [Size: M] **绿灯** 接入过期预览的重新上传引导和客户端修订冲突的刷新操作，清理与旧预览绑定的编辑状态。
  - 依赖：T093。主要文件：`frontend/src/stores/imports.ts`、`frontend/src/pages/ImportBatchPage.vue`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/pages/PreviewConflict.test.ts`。完成判据：旧预览引导新批次，旧页面刷新同一批次；均不自动重放提交。来源：`spec.md` AC-23；`plan.md` §3 核心 DTO 与错误语义、页面与状态。

### T093–T094 验证证据

使用 Node `24.22.3` 和项目锁定的 pnpm `12.22.0`。红绿灯使用相同的 `PreviewConflict.test.ts` 和共享的 `preview-stale.json`。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| AC-23 两类 409 的页面操作 | 3 项中 2 项断言失败。过期预览缺少重新上传入口，其他 409 仍显示修订冲突的刷新操作。旧修订号刷新用例通过。 | 3 项通过。过期预览显示可见的退回结果，可重新上传并进入新批次。旧修订号刷新当前批次和行数据，再次显式提交使用最新修订号。两条路径均不自动重放提交。其他 409 保留错误提示和请求标识。 |

前端全量单测 10 个文件共 136 项通过，类型检查、生产构建和 `git diff --check` 通过。

- [x] T095 [REQ-02] [AC-19] [AC-23] [ARCH-03] [Phase 6] [Size: M] **集成验证** 验证同一范围下两连接并行提交相同文件、同批重试及成功响应丢失后重试；控制两事务到达范围锁的先后。
  - 依赖：T090。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ConcurrentImportTest.java`。
  - 验证：在真实 MySQL 运行 ConcurrentImportTest，比较成功键、来源、发布、批次 ID 及受理次数。完成判据：每种时序只有一次正式生效，获准重试取得原结果；已提交记录无重复来源写入。来源：`spec.md` AC-19、AC-23；`plan.md` §2 事务与并发、§5 当前验收逐项映射。

- [x] T096 [REQ-02] [AC-19] [AC-21] [AC-23] [ARCH-03] [Phase 6] [Size: M] **集成验证** 注入部分正式写入后的数据库异常，以及仅回滚失败语句的锁等待超时和死锁，随后以同批次重试。
  - 依赖：T095。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportTransactionRollbackTest.java`。
  - 验证：在真实 MySQL 运行 ImportTransactionRollbackTest，对比故障前后两库中本次操作涉及的数据；解除故障后重试。完成判据：意外故障显式失败；本次正式发布、来源、标识、提交核验结果、成功键和批次终态整笔回滚，重试仅生效一次。来源：`spec.md` AC-19、AC-21、AC-23；`plan.md` §2 事务与并发、§5 事务故障注入（INV-07）。

- [x] T097 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-04] [Phase 6] [Size: M] **集成验证** 验证上传、预览、核验、提交、批次和发布查询的实时权限；在预览后撤账号/角色/范围或单独撤来源用途，模拟权限服务断连与超时。 通过受控测试写入口按与提交相同的锁协议修改来源用途。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/security/RevokedPermissionTest.java`。
  - 验证：用两会话及真实两库运行 RevokedPermissionTest，在锁内最终权限检查前后分别设置同步点，并让授权来源撤销与提交竞争同一范围锁；检查状态码、分页总数和正式库快照。完成判据：准入前撤权阻断写入，之后撤用户授权按 B2 合成口径处理；来源撤销与写入按范围锁排序；依赖故障为 503 并回滚，受限对象无披露。来源：`spec.md` AC-24、AC-25；`plan.md` §2 事务与并发、§4 身份与服务信任、§5 当前验收逐项映射。

### T095–T097 验证证据

使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16`、专用 MySQL `8.4.13` 的 `user_db` 与 `data_db`。T097 沿用 Phase 5 暂缓的排期，经 MockMvc 的数据服务安全链、真实 mTLS 授权接口和两个真实签名会话独立验证后端。

| 检查 | 实测结果 |
| --- | --- |
| T095 `ConcurrentImportTest` | 4 项通过。控制两条连接的范围锁取得顺序，分别验证两个预览的提交顺序及同批并行重试。每种时序恰有一个批次生效，只留下一个成功键、一条发布及一条来源证据。模拟调用方丢弃成功回执后，同批重试和同文件重传均返回原批次。 |
| T096 `ImportTransactionRollbackTest` | 3 项通过。事务内已写出发布、来源、标识、成功键及批次终态后，分别触发 MySQL 1062、1205、1213。锁等待超时场景确认 `innodb_rollback_on_timeout=0`。回滚后数据服务八张相关表和用户服务的对应授权与故障前一致，同批重试只生效一次。 |
| T097 `RevokedPermissionTest` | 9 项通过。准入前撤销账号、角色或范围分别返回 401、403、403。上传后、预览准入前撤权阻断预览。按 B2 合成口径，准入后的用户撤权影响后续请求。来源用途撤销与提交按范围锁排序，撤销展示后分页总数为零、详情返回 404。连接断开与超时均返回 503，正式数据保持原样，依赖恢复后可提交。 |

复跑时使用已迁移的独立双库和合成范围，设置 `DATA_DB_TEST_URL`、`DATA_DB_TEST_PASSWORD`、`USER_DB_TEST_URL`、`USER_DB_TEST_PASSWORD`。T097 另外通过 `REVOCATION_TEST_USER_URL` 指定用户服务公开入口，按 T015、T019 配置内部 mTLS 和 JWT 公钥。

```bash
./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConcurrentImportTest,ImportTransactionRollbackTest,RevokedPermissionTest test
./backend/mvnw -f backend/pom.xml -pl data-service clean verify
./backend/mvnw -f backend/pom.xml -pl user-service verify
```

数据服务全量 223 项、用户服务全量 74 项通过，均为 0 项失败、0 项执行错误、0 项跳过。

- [x] T098 [REQ-02] [AC-18] [AC-24] [ARCH-02] [Phase 6] [Size: S] **红灯** 编写有界解析与文件处理失败的失败测试。使用合成环境的小配额覆盖上传体积、解压、行数、并发上限和正常文件；验证解析 I/O 故障与内容错误可区分。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/parse/UploadLimitsTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=UploadLimitsTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-18、AC-24；`plan.md` §4 数据保护、§5 当前验收逐项映射。

- [x] T099 [REQ-02] [AC-18] [AC-24] [ARCH-02] [Phase 6] [Size: M] **绿灯** 对解析资源设置合成环境可验证的边界；超处理上限走 413，业务内容问题走 422，意外故障保留诊断。
  - 依赖：T098。主要文件：`backend/data-service/src/main/java/com/yt/data/parse/UploadLimits.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/resources/application.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=UploadLimitsTest test`。完成判据：达到上限时停止处理且零正式写入；合成测试值可配置，不作为生产容量承诺。来源：`spec.md` AC-18、AC-24；`plan.md` §4 数据保护、§5 当前验收逐项映射。

- [x] T100 [REQ-02] [AC-24] [ARCH-02] [Phase 6] [Size: M] **红灯** 编写上传链路暂存清理的失败测试。通过 Nginx、网关和 multipart 入口上传可定位的合成标记，观察正常、超限和中断后的磁盘、暂存卷和日志。
  - 依赖：T099。主要文件：`backend/data-service/src/test/java/com/yt/data/parse/UploadRetentionTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=UploadRetentionTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-24；`plan.md` §4 数据保护、§5 当前验收逐项映射。

- [x] T101 [REQ-02] [AC-24] [ARCH-02] [Phase 6] [Size: M] **绿灯** 配置上传流转发和限额，限制代理缓冲；Servlet 需要暂存时使用有配额的内存卷，结束或中断时清理。
  - 依赖：T100。主要文件：`deploy/nginx/nginx.conf`、`deploy/compose.yaml`、`backend/gateway-service/src/main/resources/application.yml`、`backend/data-service/src/main/resources/application.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=UploadRetentionTest test`。完成判据：原文件及合成联系信息未落持久盘，暂存卷处理后清空；网关和代理日志无请求体。来源：`spec.md` AC-24；`plan.md` §4 数据保护、§5 当前验收逐项映射。

- [x] T102 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-02] [Phase 6] [Size: M] **集成验证** 验证包含许可技能与超范围联系信息的双格式样本，贯穿上传、错误、差异、核验、提交和查询，比较“可留存”与“可展示”的投影。
  - 依赖：T101、T097。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportPrivacyTest.java`、`tests/fixtures/imports/privacy.xlsx`、`tests/fixtures/imports/privacy.csv`。
  - 验证：运行 ImportPrivacyTest，检查正式表、预览、批次、来源、核验、错误、日志、临时目录及 API 响应。完成判据：合成联系标记在持久介质和输出中均无命中；许可技能、来源和脱敏片段可核对，缺少必要差异查看权时拒绝核验及提交。来源：`spec.md` AC-24、AC-25；`plan.md` §4 数据保护、§5 当前验收逐项映射。

### T098–T102 验证证据

使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和专用 MySQL `8.4.13`。上传链路及隐私验收从独立 Compose 环境的 HTTPS Nginx 入口进入，经过实际网关和 Servlet multipart 处理。Phase 5 按本次排期暂缓。

| 检查 | 红灯实测 | 验证结果 |
| --- | --- | --- |
| T098–T099 `UploadLimitsTest` | 首轮 10 项中 5 项断言失败。超行数、解压量及并发的请求仍创建预览，无效 Excel 返回 500。补充的非 UTF-8 CSV 和截断 Excel 也先观察到 500。 | 12 项通过。超限返回 413 且不创建批次，文件内容问题返回可查询的 422，意外读取故障返回带请求标识的 500。 |
| T100–T101 `UploadRetentionTest` | 3 项中 2 项断言失败。超过合成入口上限的请求收到 `100 Continue`，Nginx 缺少专用限额内存卷。 | 3 项通过。入口可在读取超限请求体前拒绝，Servlet 文件超限返回 413。正常、超限及中断后暂存清空，观察到中断前的文件写在限额内存卷中。服务日志和候选暂存路径均未发现合成标记。 |
| T102 `ImportPrivacyTest` | 集成验收。 | CSV 和 Excel 均通过。合成联系标记未在相关数据库记录、API、暂存和日志中检出。仅获准留存的薪资保留在库中，技能、来源和脱敏片段可查询。撤去招聘人数展示权后，核验与提交返回 403，数据库快照一致。 |

合成默认配额为请求 2 MiB、文件 1 MiB、Excel 解压总量 16 MiB、每文件 10,000 个数据行、每个数据服务实例 4 个并发解析。Nginx 与数据服务各使用 64 MiB 限额内存卷。生产容量和留存口径仍按 B4 确认。

复跑 `UploadLimitsTest` 使用配置了 `DATA_DB_TEST_URL`、`DATA_DB_TEST_PASSWORD` 的专用数据库。执行 `UploadRetentionTest` 和 `ImportPrivacyTest` 时先启用已迁移的独立 Compose 项目和合成分析员，并提供 `USER_DB_TEST_URL`、`USER_DB_TEST_PASSWORD`、`UPLOAD_CHAIN_TEST_URL`、`UPLOAD_CHAIN_TEST_CERTIFICATE`、`UPLOAD_CHAIN_TEST_USERNAME`、`UPLOAD_CHAIN_TEST_PASSWORD`、`UPLOAD_CHAIN_TEST_PROJECT`、`UPLOAD_CHAIN_TEST_COMPOSE_ENV`。使用 Compose 覆盖文件时，通过 `UPLOAD_CHAIN_TEST_COMPOSE_OVERRIDE` 提供路径。

数据服务全量 240 项、网关路由和错误回归 39 项、前端 HTTP Client 和导入 Service 回归 37 项均通过。数据服务全量为 0 项失败、0 项执行错误、0 项跳过。Compose 配置检查、Nginx `nginx -t` 和 `git diff --check` 均通过。

- [x] T103 [REQ-01] [AC-25] [ARCH-08] [Phase 6] [Size: M] **红灯** 编写限流与 Redis 故障的失败测试。用独立 Redis 和 WebTestClient 按可信代理来源测试登录、按已验证用户测试保护路由，覆盖限额与 Redis 不可用。
  - 依赖：T088。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/security/GatewayRateLimitTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=GatewayRateLimitTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-25；`plan.md` §4 网关限流、§5 分层测试策略。

- [x] T104 [REQ-01] [AC-25] [ARCH-08] [Phase 6] [Size: M] **绿灯** 扩展 Gateway RateLimiter，区分令牌桶拒绝与依赖错误，复用统一错误体。
  - 依赖：T103。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/security/GatewayRateLimiter.java`、`backend/gateway-service/src/main/java/com/yt/gateway/config/PublicRoutes.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=GatewayRateLimitTest test`。完成判据：正常请求可转发，触发限额为 429，Redis 故障为 503，两者均回传 requestId。来源：`spec.md` AC-25；`plan.md` §4 网关限流、§5 分层测试策略。

### T103–T104 验证证据

按本次排期暂缓 Phase 5。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和独立 Redis `7.4.11`，通过 WebTestClient 经过实际网关路由和认证链。全量回归另使用独立 Nacos `2.5.5` 和 MySQL `8.4.13`。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| 登录来源与受保护用户 | 4 项应返回 429 的请求均被转发并返回 200。 | 可信 Nginx 对端提供的单个有效 IP 可分别限流。非可信、缺失或无效转发来源时使用实际连接对端。受保护接口按已验证的 JWT 主体共享同一限额。耗尽后返回带请求标识的 429，未转发至下游。 |
| Redis 故障与恢复 | 在 Redis 命令暂停窗口内，预期 503 的请求仍被转发并返回 200。 | 登录及受保护接口均返回带请求标识的 503，未转发至下游。Redis 恢复后可继续转发。 |

用空的专用 Redis 复跑，设置 `RATE_LIMIT_TEST_REDIS_PORT` 和 `RATE_LIMIT_TEST_REDIS_PASSWORD`，执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=GatewayRateLimitTest test`。同样的 5 项行为断言先全部失败，再全部通过。限流测试的发现替身限制在专用测试 profile。

合成默认配额为登录每秒补充 1 个令牌、桶容量 5，受保护接口每秒补充 10 个、桶容量 20，每次请求消耗 1 个。Compose 以 Nginx 服务名解析可信代理对端，生产配额仍按 B4 确认。

网关 `clean verify` 共 51 项通过，含 7 项真实 Nacos 发现回归，0 项失败、0 项执行错误、0 项跳过。前端 HTTP Client 21 项通过。Compose 配置检查及 `git diff --check` 通过。

- [x] T105 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-09] [Phase 6] [Size: M] **红灯** 编写跨服务请求标识与最小日志的失败测试。使同一请求贯穿网关、数据服务和内部授权查询，分别捕获成功与拒绝日志；查验合成凭据、JWT、文件及依据标记。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/security/ImportRequestTraceTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportRequestTraceTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-24、AC-25；`plan.md` §4 可观测性、身份与服务信任。

- [x] T106 [REQ-01] [REQ-02] [AC-24] [AC-25] [ARCH-09] [Phase 6] [Size: M] **绿灯** 传播网关 requestId，以 SLF4J/Logback 记录服务名、结果、适用的批次 ID、行数和分段耗时。
  - 依赖：T105。主要文件：`backend/data-service/src/main/java/com/yt/data/security/AuthorizationClient.java`、`backend/data-service/src/main/java/com/yt/data/config/ImportRequestLog.java`、`backend/user-service/src/main/java/com/yt/user/config/AuthorizationRequestLog.java`、`backend/gateway-service/src/main/java/com/yt/gateway/web/RequestIdFilter.java`、`backend/user-service/src/main/resources/application.yml`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportRequestTraceTest test`。完成判据：三服务可用同一标识关联，适用的字段齐全；日志不含敏感标记。来源：`spec.md` AC-24、AC-25；`plan.md` §4 可观测性、身份与服务信任。

- [x] T107 [REQ-01] [REQ-02] [AC-02] [AC-25] [ARCH-08] [ARCH-09] [Phase 6] [Size: M] **红灯** 编写内网存活和就绪探针的失败测试。检查三服务健康端点；断开各自关键依赖再恢复，分别检查进程存活、就绪和公开路由。
  - 依赖：T104、T106。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/config/ServiceHealthTest.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=ServiceHealthTest test`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-02、AC-25；`plan.md` §4 可观测性、§6 M3 并发、撤权与依赖故障验收。

- [x] T108 [REQ-01] [REQ-02] [AC-02] [AC-25] [ARCH-08] [ARCH-09] [Phase 6] [Size: M] **绿灯** 配置对应服务的存活与关键依赖就绪检查，通过内网提供检查入口。
  - 依赖：T107。主要文件：`backend/gateway-service/src/main/resources/application.yml`、`backend/user-service/src/main/resources/application.yml`、`backend/data-service/src/main/resources/application.yml`、`deploy/compose.yaml`、`backend/gateway-service/src/main/java/com/yt/gateway/config/DependencyHealth.java`。
  - 验证：在项目根执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=ServiceHealthTest test`。完成判据：进程存活可与依赖就绪独立判断，关键依赖失效后就绪失败，恢复后就绪通过，公开入口无法访问运维端点。来源：`spec.md` AC-02、AC-25；`plan.md` §4 可观测性、§6 M3 并发、撤权与依赖故障验收。

### T105–T108 验证证据

按本次排期暂缓 Phase 5（含 T088）。使用 JDK `1.8.0_514`、Maven Wrapper `3.9.16` 和独立合成 Compose 环境。请求经 Nginx HTTPS 入口，内部授权调用沿用双向 TLS。验收环境关闭了 Nacos 鉴权。

| 检查 | 红灯实测 | 绿灯实测 |
| --- | --- | --- |
| T105–T106 `ImportRequestTraceTest` | 1 项断言失败。响应带请求 ID，网关缺少对应的最小日志。 | 1 项通过。上传 201、核验 200 和越权查询 403 的请求分别在三服务关联。可见批次记录批次 ID 和行数，日志未检出合成账号、凭据、JWT、文件或核验依据标记。 |
| T107–T108 `ServiceHealthTest` | 9 项中 8 项失败。内网探针返回 404 或 401，公网拒绝访问的用例通过。 | 9 项通过。断开及恢复 Redis、MySQL、Nacos、用户服务和数据服务时，受影响服务的就绪状态从 200 变为 503 并恢复 200，仍运行的服务存活为 200。Nginx 对运维路径返回 404。 |

日志验收沿用 T102 的独立范围及 `UPLOAD_CHAIN_TEST_*` 配置。探针验收通过 `SERVICE_HEALTH_TEST_PROJECT` 指定可断开依赖的独立 Compose 项目，沿用 `UPLOAD_CHAIN_TEST_COMPOSE_ENV` 和可选的 `UPLOAD_CHAIN_TEST_COMPOSE_OVERRIDE`。用例等待依赖恢复及 Nacos 重新注册后再发起后续检查。动态映射 MySQL 宿主机端口时，故障恢复后重新读取端口再执行数据库回归。

网关回归 51 项、用户服务全量 74 项、数据服务 `verify` 全量 241 项均通过，0 项失败、0 项执行错误、0 项跳过。默认 Compose 配置确认三个 Java 服务的就绪探针使用内网端口，`nginx -t` 和 `git diff --check` 均通过。

## Phase 7 · M3 · 浏览器回归与交付核对（旧排期，见[新版 M3 待办](#新版-m3-待办)）

- 旧版待办摘录 T109 [REQ-01] [REQ-02] [AC-19] [AC-23] [AC-24] [AC-25] [ARCH-10] [Phase 7] [Size: M] **出口** 执行双会话浏览器验收：两用户先后修改同一发布、预览后撤权、权限服务不可用、限流、成功响应丢失及隐私样本。
  - 依赖：T094、T096、T097、T102、T104、T108。主要文件：`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：通过 Nginx 运行 Playwright 的 import-failures.spec.ts，核对页面、请求 ID 和数据库状态；仅运行当前三服务及其基础设施；另分别断开 Redis、触发 429 及中断权限服务，检查页面恢复路径与限制。完成判据：用户能按错误码选择重传、刷新或稍后重试；未披露受限内容；丢失响应后重试取得原结果且只生效一次。来源：`spec.md` AC-19、AC-23、AC-24、AC-25；`plan.md` §3 前后端联动验证约束、§6 M3 并发、撤权与依赖故障验收。

- 旧版待办摘录 T110 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-24] [AC-25] [AC-26] [ARCH-10] [Phase 7] [Size: M] **回归** 执行人工导入完整回归，把每项 AC 的 Excel 和 UTF-8 CSV 结果并排核对；并发、故障和隐私断言保留服务端与数据库证据。
  - 依赖：T109。主要文件：`frontend/tests/e2e/manual-import.spec.ts`、`frontend/tests/e2e/review-import.spec.ts`、`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：在宿主机实际 JDK 8 执行 `./backend/mvnw -f backend/pom.xml verify`。按 T002 使用冻结锁文件安装，运行 `pnpm --dir frontend run typecheck`、`pnpm --dir frontend exec vitest run`、`pnpm --dir frontend run build` 和 `pnpm --dir frontend exec playwright test`，覆盖三组浏览器用例。每个 AC、每种格式重置相同两库基线、权限、限流状态及故障条件。完成判据：10 × 2 个验收单元均有通过记录；业务结果等价，独立生成的 ID、请求标识和时间按语义比对；AI 和课程服务停用时全链路通过。来源：`spec.md` AC-02、AC-18、AC-19、AC-20、AC-21、AC-22、AC-23、AC-24、AC-25、AC-26；`plan.md` §5 当前验收逐项映射、§6 M3 并发、撤权与依赖故障验收。

- 旧版待办摘录 T111 [ARCH-10] [Phase 7] [Size: S] **交付核对** 登记构建使用的实际 JDK、Wrapper 所用 Maven、Node、pnpm、Docker 引擎和 Compose 版本，以及 T110 各构建和测试命令的执行结果。汇总 M1–M3 的验证证据及 B1–B5 的上线限制，核对本清单勾选状态与实际结果。
  - 依赖：T110。主要文件：`tasks.md`。
  - 验证：逐项查阅失败/通过测试记录、两格式验收矩阵、运行环境版本和里程碑出口证据；核对本文后续事项。完成判据：每项已勾选任务均有对应证据；失败项保留未完成状态；合成验收结论与生产待决事项分别记录。来源：`plan.md` §1 Spec 审查、§5 当前验收逐项映射、§6 端到端里程碑。

## 新版 M1 待办

**字段映射与导入** · 沿用 T060 的独立 Compose、合成账号和 Playwright 环境配置。新增迁移在专用 data_db 上按 V006 → V007 顺序验证。在同一 M1 交付中同步切换生产路由、操作授权、MVC 契约与共享样例、HTTP Mock、正式页面及使用旧上传契约的既有测试。先保留仍有效的断言，涉及旧行为的测试改为明确执行上传、保存映射和重传预览。

- [x] T112 [REQ-02] [AC-02] [AC-27] [AC-28] [AC-29] [ARCH-05] [ARCH-10] [Phase 8] [Size: M] [P] **样本** 准备同源的四份合成文件与逐列、逐行期望。加入重名列和 X、B、C、E 分表用例，每行补足获准来源、实际取得时间及可回查出处。
  - 依赖：T061。主要文件：`tests/fixtures/imports/mapping-cases.json`、`tests/fixtures/imports/standard.xlsx`、`tests/fixtures/imports/standard.csv`、`tests/fixtures/imports/aliases.xlsx`、`tests/fixtures/imports/aliases.csv`、`backend/data-service/src/test/java/com/yt/data/parse/ImportCaseFilesTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportCaseFilesTest test`，使用 POI 和 Commons CSV 独立读回文件并与 JSON 样本比对。完成判据：四组业务值一致；X 华东保留为地区，B 核实招聘主体且证券代码不作发布编号，C 下属人数不作招聘人数，E 月薪可映射且缺行业可提交。来源：spec.md AC-02、AC-27、AC-28、AC-29；db-design.md §CnOpenData 上市公司招聘分表的合成验收；plan.md §5。
  - 实测：以旧版双格式样本作为输入时，四项文件断言均因业务行数不符失败。换成同源四份样本后，ImportCaseFilesTest 共 17 项通过。两种读取器均按列位置还原 X、B、C、E 四行，核对重名列、来源、取得时间、出处与逐行分析缺项。

- [x] T113 [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31] [ARCH-03] [ARCH-10] [Phase 8] [Size: M] [P] **样本** 在一次性 MySQL 8.4 验收库按已交付迁移建至 V006，装载含 COMMITTED、REJECTED、READY、REVIEW_REQUIRED 的旧批次及合法来源、核验、成功文件键。
  - 依赖：T081。主要文件：`backend/data-service/src/test/resources/fixtures/v006_batches.sql`、`backend/data-service/src/test/java/com/yt/data/mapper/LegacyBatchFixtureTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=LegacyBatchFixtureTest test`。完成判据：迁移前可按 ID 核对每个基线的状态、正式值、出处、已有核验、成功键与时间，重复初始化结果一致。来源：spec.md AC-19、AC-29、AC-30、AC-31；db-design.md §从 V006 增量迁移、TABLE-17、CONSTRAINT-13–15。
  - 实测：在已迁移至 V006 的空验收库中，状态查询得到空集，期望的四态断言失败。装载种子后 LegacyBatchFixtureTest 通过。Testcontainers 分别启动两个一次性 MySQL 8.4/InnoDB 实例，独立重建后均可按 ID 核对招聘人数 5、来源证据、人数核验与两个已提交批次的原成功文件键。

- [x] T114 [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31] [ARCH-01] [ARCH-03] [Phase 8] [Size: M] **红灯** 编写V006 升级测试。用历史种子和从空库起建两条路径，断言新状态、映射主外键、旧终态和成功键完整、待提交旧批次禁提。
  - 依赖：T113。主要文件：`backend/data-service/src/test/java/com/yt/data/mapper/MappingMigrationTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingMigrationTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-29、AC-30、AC-31；db-design.md §从 V006 增量迁移、TABLE-17、CONSTRAINT-13–15。
  - 实测：JDK 8、Maven Wrapper 3.9.16，MappingMigrationTest 两条路径均命中预期断言，2 项失败、0 错误、0 跳过。空库起建仍只有四态，列映射主外键查询为空。历史批次 13、14 期望均为 MAPPING_REQUIRED，实际分别为 READY、REVIEW_REQUIRED。使用原修订号 2、1 调用提交 Mapper，期望受影响行数 [0, 0]，实际 [1, 0]，探测事务已回滚。旧终态、来源核验与成功文件键断言通过。

- [x] T115 [REQ-02] [AC-19] [AC-29] [AC-30] [AC-31] [ARCH-01] [ARCH-03] [Phase 8] [Size: M] **绿灯** 追加 V007 建立 import_column_mapping，扩展六态及终态时间检查、文件名、处理时间、城市、行业与行缺项。将缺已确认映射的历史活动预览退回映射步骤。
  - 依赖：T114。主要文件：`backend/data-service/src/main/resources/db/migration/V007__batch_column_mapping.sql`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingMigrationTest test`。完成判据：两种建库路径得到一致结构；旧终态、逐行结果及核验完整；历史文件名为 null，时间按完成再创建回填，无法证实的历史缺项保留 NULL。来源：spec.md AC-19、AC-29、AC-30、AC-31；db-design.md §从 V006 增量迁移、TABLE-17、CONSTRAINT-13–15。
  - 实测：在 JDK 1.8.0_514、Maven Wrapper 3.9.16 和 MySQL 8.4.13/InnoDB 下，追加 V007 前复现 T114 的 2 项业务断言失败。追加后按上列命令复跑，空库起建和 V006 历史批次升级均通过。历史批次 13、14 均转为 MAPPING_REQUIRED，持原修订号提交分别影响 0 行。旧终态、逐行结果、核验及成功文件键均通过核对，历史处理时间按完成时间优先、创建时间兜底回填，未知文件名和无法证实的缺项均为 NULL。
  - 回归：在独立 Compose 验收环境执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，249 项通过，0 失败、0 错误、0 跳过。另在真实库验证 9 个列映射约束场景，涵盖重名列、多个 NULL 目标、重复源列位置、跨范围外键及非法字段值。

- [x] T116 [REQ-02] [AC-02] [AC-27] [ARCH-05] [Phase 8] [Size: M] **红灯** 编写按位置解析表头测试。覆盖 XLSX/CSV 标准、异名和同名重复列；断言第 1 列与任一重名列可单独选择，精确长整数、Excel 日期和 CSV 多行逻辑记录可往返。
  - 依赖：T112。主要文件：`backend/data-service/src/test/java/com/yt/data/parse/ImportColumnParserTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportColumnParserTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-27；plan.md §2 状态流转与不变量、§5 表格驱动设计示例。
  - 实测：JDK 1.8.0_514、Maven Wrapper 3.9.16，按上列命令运行 ImportColumnParserTest，12 项预期业务断言失败，0 执行错误、0 跳过。四份文件均逐列核对原始表头，并按 T112 映射期望还原第 2–5 逻辑行；第 5 行人数应精确保留 `900719925474099312345`，发布编号应为 `000000004`，Excel 日期单元格应读为 `2026-11-25`。
  - 单列选择覆盖两种格式的第 1、9、10 列。两个“地点”分别单选到地区时，第 9 列期望第 2 行为“华东”，第 10 列期望第 3–5 行依次为“宁波市”“南京市”“杭州市”。两份 CSV 均在内存中于跨行出处后追加首条数据，期望跨行内容完整保留在第 5 行，追加记录为第 6 行。两种解析器收到从 1 起的列选择后仍按从 0 起的索引取值，12 项均在第 2 行报告“第 1 列有数据但缺少表头”，尚未读到精度、日期及跨行值断言。
  - 回归：为传入列选择，在 CSV 和 Excel 解析器各增加一个包内入口，原调用继续使用既有模板映射。ImportCaseFilesTest、ExcelImportParserTest、CsvImportParserTest 共 32 项通过，0 失败、0 错误、0 跳过。

- [x] T117 [REQ-02] [AC-02] [AC-27] [ARCH-05] [Phase 8] [Size: M] **绿灯** 分离标准目标字典和原始表头，按 1 起的列位置读取值，保留同名预填、人工、未匹配三种含义。
  - 依赖：T116。主要文件：`backend/data-service/src/main/java/com/yt/data/parse/ImportTemplate.java`、`backend/data-service/src/main/java/com/yt/data/parse/ExcelImportParser.java`、`backend/data-service/src/main/java/com/yt/data/parse/CsvImportParser.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportColumnParserTest test`。完成判据：四份文件经指定映射可还原同一组值；原列位置与逻辑行号可逐项核对。来源：spec.md AC-02、AC-27；plan.md §2 状态流转与不变量、§5 表格驱动设计示例。
  - 实测：先复跑 ImportColumnParserTest，12 项均在第 2 行报告“第 1 列有数据但缺少表头”。按从 1 起的源列位置读取后，原 12 项全部通过。四份样本还原相同值，第 1 列及重名“地点”的第 9、10 列均可独立选择，精确人数 `900719925474099312345`、发布编号 `000000004`、Excel 日期 `2026-11-25` 均与期望一致。两份 CSV 的跨行出处均保留在第 5 逻辑行，追加记录位于第 6 行。
  - 匹配方式：ImportTemplateMappingTest 通过，覆盖同名预填 SAME_NAME、人工选择 MANUAL 和未匹配 UNMATCHED，并核对更改目标后保留源列名与位置。原上传入口继续校验既有模板。
  - 回归：在独立 Compose 环境（MySQL 8.4.13/InnoDB）执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，262 项通过，0 失败、0 错误、0 跳过，BUILD SUCCESS。

- [x] T118 [REQ-02] [AC-27] [AC-28] [ARCH-05] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写整组列选择测试。重名列可选不同目标、多个空目标可跳过；两列及三列同选非空目标均逐列指出位置。另测非法位置、未知目标、无依据的岗位编码。
  - 依赖：T117。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ColumnSelectionTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ColumnSelectionTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-27、AC-28；plan.md §2 状态流转与不变量、§5 表格驱动设计示例；db-design.md CONSTRAINT-13。
  - 实测：按上列命令执行 10 个表驱动用例，7 项通过、3 项业务断言失败、0 错误、0 跳过。测试直接调用 T117 的整组选择入口 `ImportTemplate.selectedFields`，本次仅将该方法改为公开可见。
  - 通过：两个“地点”分别映射为地区和工作城市；多个空目标可跳过；修正后仅第 2 列映射地区可接受。五列表头拒绝位置 -1、0、6，拒绝第 1 列选择字典外目标 `unknownTarget`。
  - 红灯：第 1、3 列同选 `region`，期望 `DUPLICATE_TARGET_MAPPING` 且问题项恰为 `(1, region)、(3, region)`；第 1、2、3 列同选 `workCity`，期望同一码且问题项恰为 `(1, workCity)、(2, workCity)、(3, workCity)`。两组实际均被接受，未返回错误码或问题项。第 4 列“岗位编码”在未提供单次招聘发布识别依据时选择 `sourcePublicationNumber`，期望拒绝，实际也被接受。

- [x] T119 [REQ-02] [AC-27] [AC-28] [ARCH-05] [ARCH-06] [Phase 8] [Size: M] **绿灯** 校验整组选择的列位置、目标字典和单次发布识别依据，收集全部重复目标及其源列位置。
  - 依赖：T118。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ColumnSelection.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ColumnSelectionTest test`。完成判据：同一目标最多一个有效源列；修正后可保存，未覆盖必要目标可先保存留待校验。来源：spec.md AC-27、AC-28；plan.md §2 状态流转与不变量、§5 表格驱动设计示例；db-design.md CONSTRAINT-13。
  - 定向验证：改动前复现 T118 的 3 项失败。改动后用 `-Dtest=ColumnSelectionTest,ColumnSelectionIdentityBasisTest` 复跑，原 10 项全部通过。重复非空目标返回 `DUPLICATE_TARGET_MAPPING`；两列冲突的问题项为 `(1, region)、(3, region)`，三列冲突为 `(1, workCity)、(2, workCity)、(3, workCity)`。无依据的岗位编码映射被拒绝。多列留空、重名列选不同目标及修正后仅保留一列均通过整组校验，缺少必要目标留待预览校验。
  - 补充验证：7 项通过。同一组内两个目标同时重复时，四个冲突位置全部返回；同一源列提交两项选择被拒绝。空串、半角空格、全角空格均不能作为本列的识别依据，即使其他列填写了依据。有本列单次招聘发布识别依据时，CSV、XLSX 均将岗位编码精确读为发布编号 `00007`。
  - 回归：在独立 Compose 环境（MySQL 8.4.13/InnoDB）运行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，279 项通过，0 失败、0 错误、0 跳过，BUILD SUCCESS。

- [x] T120 [REQ-01] [REQ-02] [AC-25] [AC-27] [ARCH-04] [Phase 8] [Size: M] **红灯** 编写分步导入授权动作测试。覆盖模板下载、上传、读/写映射、生成预览、核验、提交和查询的 action；测试错误角色、错误范围及撤权。
  - 依赖：T015。主要文件：`backend/user-service/src/test/java/com/yt/user/controller/AuthorizationControllerTest.java`、`backend/data-service/src/test/java/com/yt/data/security/AuthorizationClientTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=AuthorizationControllerTest test` 和 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AuthorizationClientTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-25、AC-27；plan.md §3 页面与状态、REST 路由；db-design.md §业务规则与事务。
  - 动作表：模板下载、读取映射、保存映射在测试中分别取名 `DOWNLOAD_TEMPLATE`、`READ_MAPPING`、`SAVE_MAPPING`，其余沿用 `UPLOAD`、`PREVIEW`、`CONFIRM`、`SUBMIT`、`QUERY_RESULT`。
  - user-service 实测：AuthorizationControllerTest 共 56 项，41 通过、15 项业务断言失败，0 错误、0 跳过。对范围 101 的数据分析员，三个新增动作各期望 204，实际均为 400。使用同一 JWT 先获准提交，再分别改为教师、仅授权范围 102、撤销角色或撤销范围，三个新动作各期望 403，12 项实际均为 400。五个既有动作的允许和拒绝断言全部通过。
  - data-service 实测：AuthorizationClientTest 共 23 项，20 通过、3 项业务断言失败，0 错误、0 跳过。客户端可请求的动作只有上述五个既有值，动作集合断言逐项报告缺少三个新增值，均未发出 mTLS 请求。对五个既有动作，真实双向 TLS 对端两次收到原 JWT、字符串范围 `"102"` 和对应 action；首次 204 放行，随后对同一 JWT 返回 403，客户端均拒绝。已有 401、超时及断连断言仍通过。

- [x] T121 [REQ-01] [REQ-02] [AC-25] [AC-27] [ARCH-04] [Phase 8] [Size: M] **绿灯** 在用户服务动作白名单和数据服务授权调用中接入对应操作，沿用同一主体与范围和 mTLS 校验。
  - 依赖：T120。主要文件：`backend/user-service/src/main/java/com/yt/user/controller/AuthorizationController.java`、`backend/data-service/src/main/java/com/yt/data/security/AuthorizationClient.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl user-service -Dtest=AuthorizationControllerTest test` 和 `./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AuthorizationClientTest test`。完成判据：合法动作受理，越权返回 401/403；依赖故障保持 503 并停止受保护操作。来源：spec.md AC-25、AC-27；plan.md §3 页面与状态、REST 路由；db-design.md §业务规则与事务。
  - user-service 定向验证：接入前复现 15 项失败。将 `DOWNLOAD_TEMPLATE`、`READ_MAPPING`、`SAVE_MAPPING` 加入白名单后，原 AuthorizationControllerTest 的 56 项全部通过。三个动作在授权范围内均返回 204；错误角色、错误范围、撤销角色及撤销范围的 12 个场景均返回 403。
  - data-service 定向验证：接入前复现 3 项动作缺失。扩展客户端动作枚举后，原 AuthorizationClientTest 的 23 项全部通过。mTLS 对端收到原 Bearer JWT、字符串 `scopeId` 和对应动作，同一 JWT 在 204 放行后再次核权，403 拒绝生效。原有 401、超时及断连的失败处理均通过。
  - 全量回归：在独立 Compose 环境（MySQL 8.4.13/InnoDB）分别执行 `./backend/mvnw -f backend/pom.xml -pl user-service clean verify` 和 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`。user-service 105 项通过，data-service 287 项通过，两次均为 0 失败、0 错误、0 跳过，BUILD SUCCESS。

- [x] T122 [REQ-01] [REQ-02] [AC-25] [AC-27] [ARCH-04] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写网关分步路由测试。用 WebTestClient 核对模板 GET、mapping GET/PUT、preview POST 的正常转发、错误方法、JWT、内部路径隔离及写请求重放。
  - 依赖：T121。主要文件：`backend/gateway-service/src/test/java/com/yt/gateway/security/PublicRoutesTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=PublicRoutesTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义。
  - 实测：按上列命令运行，63 项中 55 项通过、8 项预期业务断言失败，0 错误、0 跳过。
  - 正常转发的 4 项红灯：使用有效 JWT，请求范围 101 的模板 GET（`?format=csv`）、批次 42 的映射 GET/PUT、预览 POST。期望 data-service 收到原请求一次并返回 200，实际网关均返回 404，两个下游均收到 0 次。测试核对方法、路径及查询串、原 Bearer、请求标识，以及保存映射的 JSON 和预览的 multipart 文件与修订号。
  - 写请求的 4 项红灯：对映射 PUT 和预览 POST 分别设置下游返回 503 或收完请求后断连，期望下游恰好收到一次，网关分别返回 503 或 5xx。实际均为 404、下游 0 次，尚未触发下游故障。既有提交路由的两种故障用例均通过，实测各转发一次。
  - 拒绝与隔离：四条路由分别使用缺失、错签名、错签发者、错受众及过期 JWT，20 项均返回 401、下游 0 次。持有效 JWT 以错误方法访问分步路由的 5 项，以及 POST 访问 `/internal/authorizations/check` 和 `/api/internal/authorizations/check` 的两项均返回 404、下游 0 次。

- [x] T123 [REQ-01] [REQ-02] [AC-25] [AC-27] [ARCH-04] [ARCH-06] [Phase 8] [Size: M] **绿灯** 按路径和方法扩展公开路由白名单，将数据路由转到 data-service，保留 Bearer、requestId 和下游错误体。
  - 依赖：T122。主要文件：`backend/gateway-service/src/main/java/com/yt/gateway/config/PublicRoutes.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl gateway-service -Dtest=PublicRoutesTest test`。完成判据：仅指定方法获路由；公开入口不暴露 /internal，写请求只转发一次。来源：spec.md AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义。
  - 定向验证：先复现 T122 的 8 项失败；扩展白名单后按上列命令复跑，PublicRoutesTest 原 63 项全部通过。模板 GET、映射 GET/PUT、预览 POST 均只转发至 data-service 一次，原 Bearer、网关生成的请求标识、路径、查询串和写入请求体均通过核对。预览重传复用上传大小限制。错误方法和内部授权路径返回 404，无效或缺失 JWT 返回 401，均无下游请求。映射 PUT 和预览 POST 各在下游返回 503、收完请求后断连两种场景中实测只转发一次。
  - 下游错误体：新增映射 PUT 的 422 契约断言，先复现两个冲突项均丢失 sourceIndex。保留合法源列位置后复跑 GatewayErrorTest，10 项通过；DUPLICATE_TARGET_MAPPING 的消息、批次 42、两个问题项（第 1、3 列，目标均为 region）及本次 requestId 均可核对。
  - 全量回归：独立 Compose 环境启用 Redis 限流、Nacos 服务发现及依赖断开与恢复测试，执行 `./backend/mvnw -f backend/pom.xml -pl gateway-service clean verify`，94 项通过，0 失败、0 错误、0 跳过，BUILD SUCCESS。

- [x] T124 [REQ-01] [REQ-02] [AC-02] [AC-25] [AC-27] [ARCH-05] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写模板下载契约测试。核对 GET /import-template 默认 xlsx、显式 csv 的编码与标准表头，覆盖未知格式 400 和越权。
  - 依赖：T117、T123。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportTemplateControllerTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportTemplateControllerTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义。
  - 实测：按上列命令运行 MockMvc 测试，8 项中 1 项通过、7 项预期业务断言失败，0 错误、0 跳过。数据服务尚未注册 `GET /api/scopes/{scopeId}/import-template`。
  - 下载与格式：主体 10101 请求范围 101，省略 format、显式 xlsx、显式 csv 均期望 200，实际均为 404。成功响应须经对应解析器读回（CSV 严格按 UTF-8 解码），逐列等于 T112 的 `mapping-cases.json` 中 19 个标准源列名；本次均在状态码断言处失败，尚未取得文件。未知格式 xls、pdf 各期望 400，实际均为 404。
  - 授权：模拟用户服务拒绝教师 10102 下载范围 101 的 XLSX、拒绝分析员 10101 下载范围 102 的 CSV，两项均期望 403 且不返回附件，实际均为 404。未登录请求通过真实安全过滤链返回 401，未调用 `DOWNLOAD_TEMPLATE` 授权检查。

- [x] T125 [REQ-01] [REQ-02] [AC-02] [AC-25] [AC-27] [ARCH-05] [ARCH-06] [Phase 8] [Size: M] **绿灯** 通过授权端点输出与解析器共用目标字典的 XLSX 或 UTF-8 CSV 模板。
  - 依赖：T124。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportTemplateController.java`、`backend/data-service/src/main/java/com/yt/data/parse/ImportTemplate.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportTemplateControllerTest test`。完成判据：模板能由对应解析器读回；两格式列意义一致，授权失败不返回文件。来源：spec.md AC-02、AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义。
  - 定向验证：先复现 T124 的 7 项失败，新增端点后按上列命令复跑，原 8 项全部通过。按当前 JWT、请求的 scopeId 和 DOWNLOAD_TEMPLATE 核权后生成附件；默认 XLSX、显式 xlsx 和 UTF-8 csv 均返回 200，两种解析器读回的 19 个表头与 T112 样本逐列一致。xls、pdf 返回 400，教师和跨范围分析员返回 403 且无附件，未登录返回 401。
  - HTTPS 入口：初测已授权下载仍为 404，定位到 Nginx 公开路径白名单缺少 import-template。补入该路径后通过 `nginx -t`，经 Nginx、网关和实际授权服务复验，默认下载 `import-template.xlsx`，显式 csv 下载 `import-template.csv`，均为 200。独立读回两个文件，各仅含一行 19 个标准表头；未知格式、越权、未登录分别返回 400、403、401，均无附件。
  - 全量回归：独立 Compose 环境（MySQL 8.4.13/InnoDB）执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，295 项通过，0 失败、0 错误、0 跳过，BUILD SUCCESS。

- [x] T126 [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-27] [ARCH-02] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写上传建批契约测试。MockMvc 验证新文件 201 MAPPING_REQUIRED、成功文件 200 原批次，范围越权和超限文件分别被拒；尚不能判定来源用途时返回空示例；断言创建时未生成行预览或正式数据。
  - 依赖：T115、T119、T121。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportWriteControllerTest.java`、`tests/fixtures/contracts/mapping-required.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportWriteControllerTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-24、AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义；plan.md §2 事务与并发；db-design.md §业务规则与事务。
  - 红灯实测：先将合成基本名及表头许可写入 plan.md §4，再以 MockMvc 和独立 MySQL 8.4.13/InnoDB（V001–V007、scopes.sql）运行上列命令。16 项中 8 项通过、8 项业务断言失败，0 错误、0 跳过。
  - 四份标准／异名 CSV、XLSX 均期望 201，原入口实际均为 422。未获准名称和来源用途裁剪两项也在 201 断言处得到 422。读取后撤销 UPLOAD 期望 403，实际为 201。重传同范围成功文件已能返回 200 原批次，但响应缺少 processedAt。

- [x] T127 [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-27] [ARCH-02] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **绿灯** 切换 POST /import-batches，在有界读取和摘要计算后锁范围复核授权，复用成功键或写入批次、获准基本名、列元数据和处理时间。
  - 依赖：T126。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportWriteControllerTest test`。完成判据：标准/异名上传走同一入口；成功文件按当前授权重放，临时数据释放，预览和正式表无提前写入。来源：spec.md AC-19、AC-24、AC-25、AC-27；plan.md §3 REST 路由、核心 DTO 与错误语义；plan.md §2 事务与并发；db-design.md §业务规则与事务。
  - 绿灯实测：同一测试类 16 项全部通过，0 失败、0 错误、0 跳过。四份文件均返回 201 MAPPING_REQUIRED、修订号 “1” 和零计数。按原始字节核对 SHA-256、创建人及创建／处理时间；标准文件 19 列、异名文件 22 列均按原位置保存且未确认。建批后行预览、字段差异、正式发布、来源、标识及成功键均为零。
  - 元数据与用途：去除路径后仅保留许可基本名；未获准的名称和表头留空。异名来源未识别时示例均为 []。可识别来源逐行核对取得许可，每个目标至多留一个同时可留存和展示的脱敏示例，连同来源 ID 写入；仅留存的薪资和仅展示的地区均无示例。后续行禁止取得时整笔回滚。同范围成功文件返回 200 原批次，撤销来源取得许可后重放返回 403；锁内撤权和上传超限均未新建批次。
  - 回归：将历史预览、核验与提交用例的前置数据改由已有预览服务准备。上传、限额、查询、核验与提交相关 6 个测试类共 52 项通过。独立双库执行 data-service clean verify，Maven 汇总 288 项，284 通过、0 失败、0 错误、4 跳过，BUILD SUCCESS。未启用真实网关／用户服务的联调环境，跳过 UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest 四个测试类。
  - 暂存复核：另以真实嵌入式 Tomcat、MySQL 和测试授权桩发送 multipart 请求。处理成功与越权请求时均观察到 Servlet 已创建暂存文件；返回 201、403 和文件超限 413 后，专用 multipart 目录均为 0 个文件。

- [x] T128 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [ARCH-02] [ARCH-04] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写映射工作页读取契约测试。比较创建人、另一同范围账号及已撤权创建人访问尚无可见行的批次；检查列位置、获准示例、无授权示例空数组与 403/404 边界。
  - 依赖：T127。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/MappingViewTest.java`、`tests/fixtures/contracts/mapping.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingViewTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-24、AC-25、AC-27；plan.md §3 页面与状态、REST 路由；db-design.md §业务规则与事务。
  - 红灯实测：MockMvc 使用独立 MySQL 8.4.13/InnoDB（V001–V007 和合成来源用途）。按上列命令运行 MappingViewTest，11 项断言失败、0 错误、0 跳过。10 项首次读取应为 200，实际均为 404；另 1 项按跨范围 ID 读取应得到受控 404，实际响应缺少错误码。此时未注册 GET mapping，后续撤权与裁剪断言尚未到达。
  - 输入与契约：上传含 6 列的 CSV，包含同名“地点”列、未获准表头、可脱敏的岗位描述和仅可留存的薪资，以 mapping.json 核对完整公开响应。另用异名来源文件检查示例入库；用两个账号、两个工作状态、失效旧行和已有预览验证工作页边界。独立 Nginx HTTPS 探测使用回显上游，已有 rows 路径返回 200，mapping 被入口白名单拦下并返回 404。

- [x] T129 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [ARCH-02] [ARCH-04] [ARCH-06] [Phase 8] [Size: M] **绿灯** 实现 GET mapping，按当前用途裁剪文件名、源列名及示例，用批次创建人和当前操作/范围授权判定工作页可见性。
  - 依赖：T128。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/MappingController.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ColumnMappingMapper.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportBatchVisibility.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingViewTest test`。完成判据：返回 MappingView 的 batchId、revision 和有序 columns；未判明许可的示例既不持久留存也不展示，受限批次无披露。来源：spec.md AC-24、AC-25、AC-27；plan.md §3 页面与状态、REST 路由；db-design.md §业务规则与事务。
  - 绿灯实测：相同 MappingViewTest 11 项全部通过，0 错误、0 跳过。每次按当前主体、显式范围及 READ_MAPPING 复核；待映射／待校验批次由获准创建人读取，失效预览行不能为其他账号取得访问权。已生成结果时沿用可见行或可披露文件诊断。其他账号的不可见批次与不存在批次返回相同的受控 404（请求标识除外）；操作／范围撤权、会话失效和权限服务故障分别返回 403、401、503，错误体均无批次信息。
  - 示例与元数据：核对字符串批次 ID 和修订号、按源列位置排序的 6 列、同名及人工映射和确认状态。按合成名称许可复核原始表头；未获准表头为 null。只公开对应来源和目标字段当前均可留存及展示的示例值。岗位描述只返回“统计分析”；仅可留存的薪资、用途未判明的列均返回 []。异名来源样本的两列在 MySQL 中均为 []；收窄留存或展示许可或移除来源策略后，再读即时裁剪。MappingView 仅含 batchId、revision、columns。
  - 双账号复核：直连实际 data-service 和 user-service，使用独立 MySQL 双库、签发的 JWT 和内部 mTLS，仅关闭 Nacos 注册。两个同范围数据分析员分别登录，创建人读到 200；另一账号读本批与不存在 ID 均为 404。数据库撤销企业名称展示许可后，创建人再次读取只看到获准的来源渠道示例。撤销创建人的范围授权后，原 JWT 再读返回 403。
  - 入口与回归：Nginx 补入 mapping 路径，通过 nginx -t；HTTPS 回显上游收到原 GET 路径，额外子路径和内部路径仍为 404。网关 PublicRoutesTest 63 项、用户服务 AuthorizationControllerTest 56 项全部通过。独立双库执行 data-service clean verify，299 项中 295 项通过、0 失败、0 错误，BUILD SUCCESS。UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest 四个依赖完整联调环境的测试类按环境条件跳过。无需更新 spec.md 或 plan.md。

- [x] T130 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-28] [ARCH-02] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写保存本批映射契约测试。覆盖首次保存、重复目标、跳过多列、旧修订、越权及修正后成功；对重复请求核对所有 issues 与数据库操作前快照。
  - 依赖：T129、T119。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/SaveMappingTest.java`、`tests/fixtures/contracts/duplicate-target.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SaveMappingTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-24、AC-25、AC-27、AC-28；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md CONSTRAINT-13。
  - 实测红灯（MySQL 8.4）：先运行上述命令，15 项执行，15 项断言失败，0 错误、0 跳过。对已上传的合成批次及已有可提交预览的批次执行 PUT，首次保存期望 200、重复目标及依据不匹配期望 422、旧修订期望 409、撤权及不可见批次期望 403/404、缺少目标成员期望 400，实际均为 405。双目标冲突输入为第 1、3 列选 region，第 2、4 列选 workCity。

- [x] T131 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-28] [ARCH-02] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **绿灯** 实现 PUT mapping。在范围、批次顺序锁内复核权限与 revision，再校验整组，成功后原子保存确认状态及修订，首次保存进入 PENDING_VALIDATION。
  - 依赖：T130。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/MappingController.java`、`backend/data-service/src/main/java/com/yt/data/service/MappingService.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ColumnMappingMapper.java`、`backend/data-service/src/main/java/com/yt/data/controller/ApiExceptionHandler.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=SaveMappingTest test`。完成判据：重复目标返回 422 DUPLICATE_TARGET_MAPPING，每项含 sourceIndex 和 field；原选择、revision、预览资格和处理时间不变，保留一列后可保存。来源：spec.md AC-24、AC-25、AC-27、AC-28；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md CONSTRAINT-13。
  - 定向绿灯（MySQL 8.4.13）：首次实现后复跑 T130 的 15 项，全部通过。另为表头被裁剪的普通异名列补测按位置选择发布编号，首跑期望 200、实际 422。修正识别依据的适用范围后，复跑同一命令，16 项全部通过，0 失败、0 错误、0 跳过。
  - 首次保存 7 列，含 3 个明确跳过的目标，修订号从字符串 `"1"` 升至 `"2"`，状态变为 `PENDING_VALIDATION`，处理时间更新。只有固定文件第 7 列保存约定说明。摘要、位置、说明、目标不匹配或缺少说明均返回 422，响应未回显说明；保存结果与 GET 回读一致。
  - 在已有行的 READY 批次上，重复目标返回 422 DUPLICATE_TARGET_MAPPING，全部四项与共享错误样例一致。保留各目标的一列后原修订可保存，旧预览失效。所有拒绝用例均对比范围内批次、映射（含识别依据及示例）、预览行、字段差异及正式数据快照，原选择、修订号、预览资格与处理时间均保持原值。SAVE_MAPPING 撤权返回 403，同范围其他账号访问待映射批次及跨范围使用批次 ID 返回 404；旧修订返回 409 BATCH_REVISION_CONFLICT。
  - 回归：使用独立的 data_db、user_db 执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，315 项中 311 项通过，0 失败、0 错误，4 项因未配置上传链路与撤权联调服务按条件跳过（UploadRetentionTest、ImportPrivacyTest、ImportRequestTraceTest、RevokedPermissionTest），BUILD SUCCESS。网关 PublicRoutesTest 与 GatewayErrorTest 共 73 项全部通过。已核对 plan.md §4 的文件摘要、列位置及说明，spec.md 无需更新文档。

- [x] T132 [REQ-02] [AC-02] [AC-18] [AC-27] [AC-28] [AC-29] [ARCH-05] [Phase 8] [Size: M] **红灯** 编写映射覆盖、行错误与分析缺项测试。参数化覆盖必要目标及链接/出处组合、已映射的空行值、人数规则、四个分析字段的缺项组合和权限裁剪。
  - 依赖：T131、T112。主要文件：`backend/data-service/src/test/java/com/yt/data/service/MappedImportValidationTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappedImportValidationTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-18、AC-27、AC-28、AC-29；plan.md §2 状态流转与不变量、§5 表格驱动设计示例；db-design.md CONSTRAINT-15。
  - 实测红灯：先编写表驱动测试，首次编译缺少映射校验接口。补齐最小接口以运行原有逐行校验（尚无映射覆盖检查，分析缺项输出为空）后，按上列命令实跑 45 项，18 项通过、27 项业务断言失败，0 错误、0 跳过。6 项未在行校验前拒绝不完整映射，15 个非空分析缺项组合实际均为 []，4 个权限组合均把“华东”保留为工作城市，2 项非空城市/行业变化均未产生差异。已有行级链接／出处及人数规则通过。

- [x] T133 [REQ-02] [AC-02] [AC-18] [AC-27] [AC-28] [AC-29] [ARCH-05] [Phase 8] [Size: M] **绿灯** 先检查必要映射，再按目标逐行校验；对可入库的记录列出工作城市、行业分类、技能要求、原始发布日期中实际缺少的项。
  - 依赖：T132。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportRowValidator.java`、`backend/data-service/src/main/java/com/yt/data/parse/ImportRow.java`、`backend/data-service/src/main/java/com/yt/data/service/PublicationChanges.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappedImportValidationTest test`。完成判据：映射缺失仅定位目标；行错误返回行号、字段和原因；分析缺项允许提交，已隐藏的有值字段不误报，地区仅在明确到城市时映射为城市。来源：spec.md AC-02、AC-18、AC-27、AC-28、AC-29；plan.md §2 状态流转与不变量、§5 表格驱动设计示例；db-design.md CONSTRAINT-15。
  - 实测绿灯：复跑 T132 的同一命令，45 项全部通过，0 失败、0 错误、0 跳过。必要目标缺失时只返回 MISSING_REQUIRED_MAPPING 和目标、无行号，即使无数据行也能报告全部缺项；映射齐备但第 3 行缺值时返回该行、字段和原因。原始链接／出处在映射与行值两层均至少需一项。人数留空保持未知，前导零归一，长整数保留精度，零、负数、小数、“若干”和区间均被拒。
  - 分析缺项：四字段的 16 种缺失组合逐项核对顺序及入库资格。“华东”映射为工作城市时保持未知；留存和展示四种许可组合均已验证，只有两项许可均具备才列出该缺项。已映射但被隐藏的行业值未误报，未映射的技能要求按可见性报告。
  - 真实提交：在独立 MySQL 8.4 上用既有预览和提交服务分别处理 CSV、XLSX。两批各含一条缺少全部四项分析字段的合格新记录，均由 READY 进入 COMMITTED，正式发布的四列均为 SQL NULL。两项提交用例与上述 45 项同跑，47 项全部通过。
  - 回归：独立双库执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，362 项中 358 项通过，0 失败、0 错误，4 项因未配置外部上传链路和撤权联调服务按条件跳过（UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest），BUILD SUCCESS。实现与已确认的 plan.md §5 示例一致，spec.md 无需更新。

- [x] T134 [REQ-01] [REQ-02] [AC-18] [AC-23] [AC-25] [AC-27] [AC-28] [AC-29] [AC-30] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写重传预览与提交前置契约测试。POST preview 携带 multipart file 和字符串 revision；核对摘要不符、旧页面、缺必要映射、行错误和成功。待映射／待校验状态尝试提交。
  - 依赖：T133。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/MappedPreviewTest.java`、`tests/fixtures/contracts/missing-mapping.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappedPreviewTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-18、AC-23、AC-25、AC-27、AC-28、AC-29、AC-30；plan.md §3 REST 路由、核心 DTO 与错误语义；plan.md §2 事务与并发；db-design.md §业务规则与事务。
  - 实测红灯：MySQL 8.4 上从 HTTP 上传并保存映射后运行上述命令，10 项执行、10 项断言失败、0 错误、0 跳过。摘要不符、旧修订、缺映射、第 3 行缺来源、CSV/XLSX 成功及锁内撤权均在 POST preview 得到 404；待映射和待校验的当前修订、待校验的旧修订在 submit 也均得到 404。

- [x] T135 [REQ-01] [REQ-02] [AC-18] [AC-23] [AC-25] [AC-27] [AC-28] [AC-29] [AC-30] [ARCH-03] [ARCH-06] [Phase 8] [Size: M] **绿灯** 先有界解析和复算原文件 SHA-256，再锁内复核修订、映射与授权；据此生成并原子保存行、快照、状态和修订，提交入口检查可提交资格。
  - 依赖：T134。主要文件：`backend/data-service/src/main/java/com/yt/data/controller/ImportWriteController.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`、`backend/data-service/src/main/java/com/yt/data/controller/ApiExceptionHandler.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappedPreviewTest test`。完成判据：选错文件 409 FILE_MISMATCH；旧修订 409 BATCH_REVISION_CONFLICT；无预览 409 PREVIEW_REQUIRED；缺映射 422 MISSING_REQUIRED_MAPPING 保留待校验且无行号；缺行值 422 整批退回。上述失败均零正式写入。来源：spec.md AC-18、AC-23、AC-25、AC-27、AC-28、AC-29、AC-30；plan.md §3 REST 路由、核心 DTO 与错误语义；plan.md §2 事务与并发；db-design.md §业务规则与事务。
  - 实测绿灯：在隔离的 MySQL 8.4 上复跑 T134 原命令，最初 10 项全部通过。重传摘要不符返回 409 FILE_MISMATCH，旧修订返回 409 BATCH_REVISION_CONFLICT，两种情况均可用原文件和当前修订重试。缺来源渠道映射返回 422 MISSING_REQUIRED_MAPPING，无行号，保留原映射、待校验状态、修订号及处理时间。第 3 行映射后缺来源值返回 422，指出行号、sourceChannel 和原因，原批次整批退回。
  - 提交前置条件：待映射和待校验批次按当前修订提交均返回 409 PREVIEW_REQUIRED。CSV、XLSX 都在原批次生成预览，保存两行及匹配快照，再以新修订提交成功。失败路径及成功预览完成时均核对招聘发布、发布来源、发布标识、字段出处和成功文件记录五张表，正式写入为零。
  - 扩展验证：加入获准示例和同修订并发后，12 项中 1 项失败，重传后已获准的公司名称示例仍为空。修正示例刷新并加入两项核验依据用例后，同一命令 14 项全部通过，0 错误、0 跳过。受限示例在数据库及响应中均为空；并发请求得到一个 200、一个 409，修订只递增一次；原出处一致时保留核验，出处改变时重新核验。锁内撤权返回 403，批次快照不变。
  - 回归：双库运行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，376 项中 372 项通过，0 失败、0 错误，BUILD SUCCESS。UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest 共 4 项因未配置外部上传链路与撤权联调服务而跳过。网关 PublicRoutesTest、GatewayErrorTest 共 73 项全部通过。Nginx 配置校验通过，HTTPS multipart POST 经隔离上游验证转发到原 preview 路径，未知子路径返回 404。spec.md、plan.md 无需更新文档。

- [x] T136 [REQ-02] [AC-02] [AC-24] [AC-29] [ARCH-02] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写分析字段从预览至正式记录的投影测试。比较新建、更新、查询及迁移前缺项未知的行，核对 workCity、industryCategory、missingAnalysisFields 和发布日期。
  - 依赖：T135。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/AnalysisFieldsTest.java`、`tests/fixtures/contracts/analysis-row.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AnalysisFieldsTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-24、AC-29；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md CONSTRAINT-12/15。
  - 实测红灯：先编写 AnalysisFieldsTest 和 analysis-row.json，再运行上述命令。隔离 MySQL 8.4 从 V006 装入历史记录并升级至 V007；通过 HTTP 上传、映射、预览、提交及查询。6 项执行、6 项业务断言失败、0 错误、0 跳过。四项全缺、两种字段权限和历史记录均未返回 missingAnalysisFields；新增正式详情的工作城市读为 null；更新预览原行业值读为 null。

- [x] T137 [REQ-02] [AC-02] [AC-24] [AC-29] [ARCH-02] [ARCH-06] [Phase 8] [Size: M] **绿灯** 贯通新字段的受控预览、逐字段核验、正式写入与发布查询，按当前可见性呈现可证实的缺项。
  - 依赖：T136。主要文件：`backend/data-service/src/main/java/com/yt/data/mapper/PublicationMapper.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`、`backend/data-service/src/main/java/com/yt/data/service/ReviewPreview.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`、`backend/data-service/src/main/java/com/yt/data/controller/PublicationDtoMapper.java`、`backend/data-service/src/main/java/com/yt/data/service/SourcePolicy.java`、`backend/data-service/src/test/resources/fixtures/scopes.sql`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=AnalysisFieldsTest test`。完成判据：合规新增即使四项都缺也能提交；缺项逐键可查，空日期为 null；受限及历史不确定项不进入缺项数组。来源：spec.md AC-02、AC-24、AC-29；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md CONSTRAINT-12/15。
  - 实测绿灯：复跑 T136 同一命令，6 项通过、0 失败、0 错误、0 跳过。合规新增行的四项分析字段全缺时，预览和提交结果按 workCity、industryCategory、skillRequirements、publishedOn 顺序返回缺项，批次成功提交，发布详情与列表的空日期均为 JSON null。四项齐全时预览、正式行、列表和详情的值一致，数据库已评估缺项为 []。
  - 更新与权限：已有发布的工作城市和行业分类变更分别产生待核验差异。未填写核验依据时提交返回 422 UNCONFIRMED_UPDATE，原正式值不变。逐字段核验后两项正式值及其字段出处更新，输入留空的技能要求和发布日期保留原值。按留存、展示两类权限分别测得：裁剪的行业值不会成为缺项；收窄工作城市权限后，原有缺项从结果中隐藏；恢复行业权限也不会补造当批未获准记录的缺项。
  - 历史记录：用真实 V006 合成批次生成发布及出处，再执行 V007。第 11 批行仍可查询，人数为“5”，空日期为 null。数据库 missing_analysis_fields 仍为 SQL NULL，HTTP 返回 []；保留了历史未评估和当批已评估无缺项的区别。
  - 回归：临时双库就绪后运行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，382 项中 378 项通过，0 失败、0 错误，BUILD SUCCESS。4 项外部联调（UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest）因未配置上传链路及撤权服务按条件跳过。前端共享旧版行样例在首次回归中有 3 项比较失败；保留旧样例并在后端独立断言新增数组后，相关 5 个测试文件共 56 项全部通过。新增契约样例为 analysis-row.json。spec.md、plan.md 无需更新文档。

- [x] T138 [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-31] [ARCH-02] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写最近任务与兼容读取测试。验证成功与退回批次、尚无行的工作页、不可见批次、V006 文件名和时间回退及按授权过滤后的分页总数。
  - 依赖：T137。主要文件：`backend/data-service/src/test/java/com/yt/data/controller/ImportQueryControllerTest.java`、`tests/fixtures/contracts/recent-batches.json`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportQueryControllerTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-24、AC-25、AC-31；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md §数据生命周期管理。
  - 实测红灯：ImportQueryControllerTest 在独立 MySQL 8.4 上先装入 V006 批次再运行 V007，执行 15 项，10 项通过、5 项断言失败，0 错误、0 跳过。创建人读取无行的待映射、待校验批次分别得到 404；同范围其他账号看到 5 批（应为 3 批），两批旧预览仍被计入。保存核验后 processedAt 仍是预览时间；提交退回后库内 processed_at 也未与 completed_at 同步。

- [x] T139 [REQ-01] [REQ-02] [AC-19] [AC-24] [AC-25] [AC-31] [ARCH-02] [ARCH-06] [Phase 8] [Size: M] **绿灯** 将 fileName、processedAt 与授权投影接入批次列表/结果，在创建、保存、生成预览、核验及终态写入相应处理时间。
  - 依赖：T138。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportQueryService.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportBatchVisibility.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ImportBatchMapper.java`、`backend/data-service/src/main/java/com/yt/data/controller/ImportDtoMapper.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportQueryControllerTest test`。完成判据：列表仍按创建时间和 ID 倒序；两种终态可查获准行，终态处理时间等于完成时间；历史未知文件名返回 null，成功发布立即可查。来源：spec.md AC-19、AC-24、AC-25、AC-31；plan.md §3 REST 路由、核心 DTO 与错误语义；db-design.md §数据生命周期管理。
  - 实测绿灯：复跑 T138 同一命令，15 项全部通过，0 失败、0 错误、0 跳过。创建人的待映射、待校验批次可从列表打开，计数与行分页为空；其他账号在列表总数中看不到这两类批次，按 ID 读详情或行返回 404。对已失效但仍保存旧行的批次执行同样断言。列表按当前授权过滤后分页；较早批次即使较晚处理，顺序仍由创建时间和 ID 决定。
  - 终态与兼容：真实上传、映射、预览后分别提交成功和因未核验退回，列表和详情均与 recent-batches.json 的文件名、状态、计数和时间一致。成功行链接可立即查到正式发布；退回行可读 UNCONFIRMED_UPDATE；重提成功批次返回相同回执。V006 升级 V007 后，创建人可见 5 批，其他同范围账号仅可见 3 个终态批次。历史文件名返回 null，终态取完成时间，两批失效预览取创建时间。
  - 处理时间：比对 HTTP 和 MySQL，创建时 processedAt 等于 createdAt，保存映射和生成预览后依次推进，保存核验后等于本次核验时间；成功、退回两种终态库内 processed_at 均等于 completed_at。
  - 回归：隔离双库执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，387 项中 383 项通过，0 失败、0 错误，BUILD SUCCESS。UploadRetentionTest、ImportPrivacyTest、RevokedPermissionTest、ImportRequestTraceTest 共 4 项因未配置外部上传链路及撤权联调服务而跳过。spec.md、plan.md 无需更新文档。

- [x] T140 [REQ-02] [AC-02] [AC-24] [AC-27] [AC-28] [AC-29] [AC-31] [ARCH-06] [Phase 8] [Size: M] **红灯** 编写正式前端传输契约测试。共读后端样例；验证模板二进制响应、POST 上传、GET/PUT mapping、POST preview 的 FormData，及 issues 的 sourceIndex、行号、目标字段和文件元数据。
  - 依赖：T125、T123、T139。主要文件：`frontend/src/services/imports.test.ts`、`frontend/tests/mocks/http.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/services/imports.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-24、AC-27、AC-28、AC-29、AC-31；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测红灯：先用 MVC 共享的 mapping-required、mapping、duplicate-target、missing-mapping、analysis-row 和 recent-batches 等 JSON 编写请求与响应断言。运行上述 Vitest 命令，43 项执行、8 项通过、35 项失败。旧 Service 拒绝 MAPPING_REQUIRED，批次元数据和行分析缺项在映射时丢失，数值型人数差异未被拒绝；模板下载、GET/PUT mapping 和 POST preview 的 Service 入口尚不存在。

- [x] T141 [REQ-02] [AC-02] [AC-24] [AC-27] [AC-28] [AC-29] [AC-31] [ARCH-06] [Phase 8] [Size: M] **绿灯** 在既有 Client/Service 中提供模板下载及分步接口，更新错误、批次、行和发布类型，保留稳定错误码、精确值与服务端 revision。
  - 依赖：T140。主要文件：`frontend/src/api/http.ts`、`frontend/src/api/types/error.ts`、`frontend/src/api/types/imports.ts`、`frontend/src/api/types/publications.ts`、`frontend/src/services/imports.ts`、`frontend/src/services/publications.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/services/imports.test.ts`。完成判据：Vitest 请求与响应断言通过，执行 pnpm --dir frontend run typecheck 通过；前端与 MVC 使用同一组 JSON。来源：spec.md AC-02、AC-24、AC-27、AC-28、AC-29、AC-31；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测绿灯：同一组导入 Service 契约测试 43/43 通过，含默认 XLSX、显式 XLSX 和 UTF-8 CSV 逐字节断言。前端全量 Vitest 11 个文件、168/168 通过，typecheck 和生产构建通过。使用隔离 MySQL 复跑模板、上传、映射读取与保存、预览、分析字段、批次与发布查询共 8 个 MVC 契约测试类，95/95 通过，零跳过。

- [x] T142 [REQ-01] [REQ-02] [AC-25] [AC-27] [AC-28] [AC-30] [ARCH-07] [Phase 8] [Size: M] **红灯** 编写文件和批次修订的内存状态测试。模拟上传后进入映射、保存后重传、刷新重选同一文件、选错文件重试；检查退出流程、切换范围及登出时清除 File。
  - 依赖：T141。主要文件：`frontend/src/stores/imports.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/stores/imports.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-25、AC-27、AC-28、AC-30；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测红灯：先以待映射批次、同名不同内容的重传文件、长整数修订号和延迟响应驱动正式 Store 与内存路由。上述 Vitest 命令执行 34 项，原有 22 项通过，新增 12 项失败。上传后未提供原文件可用状态，保存映射和重新预览入口缺失。

- [x] T143 [REQ-01] [REQ-02] [AC-25] [AC-27] [AC-28] [AC-30] [ARCH-07] [Phase 8] [Size: M] **绿灯** 在正式 Store 中按批次和范围暂持 File，跟随服务器状态与修订，释放失效引用并支持刷新后重选。
  - 依赖：T142。主要文件：`frontend/src/stores/imports.ts`、`frontend/src/stores/session.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/stores/imports.test.ts`。完成判据：原文件不进入浏览器持久存储，重传携带当前文件与修订，失效请求不会把旧批次覆盖到新范围。来源：spec.md AC-25、AC-27、AC-28、AC-30；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测绿灯：上述 Store 测试 34/34 通过。核对重传 FormData 中的 File 与服务端修订号、刷新后重选与错文件重试、切换批次或范围、登出及离开正式导入路由后的引用释放和迟到响应隔离。全量回归曾暴露上传 403 误清已授权列表，修正后前端 Vitest 11 个文件、180/180 通过，typecheck 与生产构建通过。

- [x] T144 [REQ-01] [REQ-02] [AC-02] [AC-25] [AC-31] [ARCH-07] [Phase 8] [Size: M] **红灯** 编写模板下载与最近任务交互测试。从正式导入主页使用默认 XLSX 和 CSV 模板、新建批次、分别打开已提交与退回任务；覆盖历史文件名及权限不足。
  - 依赖：T143。主要文件：`frontend/src/pages/ImportListPage.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/pages/ImportListPage.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-02、AC-25、AC-31；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测红灯：在正式导入路由使用共享批次样例及模拟 HTTP 响应。上述页面测试共 17 项，11 项失败、6 项通过。旧主页缺少两种模板的下载入口，上传操作仍显示“上传并预览”，列表未展示文件名、处理时间和“导入成功”，历史文件名缺失时也未显示“未记录”。

- [x] T145 [REQ-01] [REQ-02] [AC-02] [AC-25] [AC-31] [ARCH-07] [Phase 8] [Size: M] **绿灯** 接入下载、新建导入及最近任务，显示获准基本名、批次 ID、处理时间和导入状态，链接到正式批次页与发布查询。
  - 依赖：T144。主要文件：`frontend/src/pages/ImportListPage.vue`、`frontend/src/components/import-labels.ts`、`frontend/src/pages/PublicationsPage.vue`。
  - 验证：`pnpm --dir frontend exec vitest run src/pages/ImportListPage.test.ts`。完成判据：未知历史文件名显示“未记录”，成功记录可查且不依赖自动分析，退回任务能定位获准错误。来源：spec.md AC-02、AC-25、AC-31；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测绿灯：同一页面测试 17/17 通过，覆盖默认 XLSX 与 UTF-8 CSV 下载、下载权限不足及切换范围后的迟到响应、双格式新建待映射批次、两种终态的逐行结果与已提交记录的发布查询。前端全量 Vitest 11 个文件、187/187 通过，typecheck 与生产构建通过。另在 Chromium 打开生产构建，用模拟同源接口返回合成文件，实际下载的 import-template.xlsx（4469 字节）和 import-template.csv（926 字节）均与响应逐字节一致。

- [x] T146 [REQ-02] [AC-18] [AC-24] [AC-27] [AC-28] [AC-29] [AC-30] [ARCH-07] [Phase 8] [Size: M] **红灯** 编写批次映射与分步校验交互测试。检查按位置显示重名列、可见示例、匹配方式及确认状态。分别触发重复目标、缺必要映射、选错重传文件、行错误和分析缺项。
  - 依赖：T145。主要文件：`frontend/src/pages/ImportBatchPage.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/pages/ImportBatchPage.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-18、AC-24、AC-27、AC-28、AC-29、AC-30；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测红灯：先运行指定页面测试共 15 项，原有 10 项通过，新增 5 项失败。待映射批次错误地查询行分页，页面缺少按位置编辑的列映射、原文件重传及分析缺项展示。补测旧修订刷新和退回请求标识时另取得 2 项失败、14 项通过。

- [x] T147 [REQ-02] [AC-18] [AC-24] [AC-27] [AC-28] [AC-29] [AC-30] [ARCH-07] [Phase 8] [Size: M] **绿灯** 从正式批次页编辑、保存映射并重传校验。重复目标高亮每个冲突列；可修正错误留在本批，区分退回的行与可提交的缺项。
  - 依赖：T146。主要文件：`frontend/src/pages/ImportBatchPage.vue`、`frontend/src/components/ImportColumnMapping.vue`、`frontend/src/components/ImportIssues.vue`。
  - 验证：`pnpm --dir frontend exec vitest run src/pages/ImportBatchPage.test.ts`。完成判据：用户可保留一列后重存、补足目标或重选原文件继续；新记录只缺分析字段仍能提交，空日期展示“未知”。来源：spec.md AC-18、AC-24、AC-27、AC-28、AC-29、AC-30；plan.md §3 页面与状态、核心 DTO 与错误语义、前后端联动验证约束。
  - 实测绿灯：同一批次页测试最终 16/16 通过。重复目标逐列标记并可保留选择后修正；缺映射、错文件留在本批，行错误显示退回结果和请求标识；刷新旧修订可继续，日期未知和获准分析缺项按行展示。前端全量 Vitest 11 个文件、193/193 通过，typecheck、生产构建通过。

- [x] T148 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-25] [AC-27] [AC-28] [AC-29] [AC-31] [ARCH-10] [Phase 8] [Size: M] **出口** 经正式 /scopes/:scopeId/imports 和 Nginx 运行新版 M1。每次重置两库与授权，上传 XLSX/CSV × 标准/异名四份输入。另验百行三错、重复目标纠正、缺映射与缺值、缺分析字段和新旧批次查询。
  - 依赖：T147、T125。主要文件：`frontend/tests/e2e/manual-import.spec.ts`。
  - 验证：`pnpm --dir frontend exec playwright test tests/e2e/manual-import.spec.ts`，并从 Vite 同源入口复验登录及批次请求。完成判据：四次校验、拟提交变更和入库业务值一致；获准示例对列正确；两种终态结果可查，越权请求无披露，保存 422 不覆盖原选择。来源：spec.md AC-02、AC-18、AC-25、AC-27、AC-28、AC-29、AC-31；plan.md §5 当前验收逐项映射、§6 M1 字段映射与导入；db-design.md §验收验证矩阵。
  - 实测出口：在新建的独立 Compose 项目经 HTTPS Nginx、真实网关、用户服务和数据服务运行指定 Playwright 命令，最终 3/3 通过（22.8 秒）。四份输入各自重置 MySQL 双库、账号与来源授权，下载对应模板，保存映射后重传；逐列核对获准示例，四次均拟新增并正式新增 4 条，逐行字段、缺项、出处、警告、发布详情及数据库业务值一致。两种异名输入均验证重复目标 422 保留原映射与页面选择，跳过来源渠道后预览缺映射、提交 409，补足后成功。同一列已映射但第 3 行来源为空则整批退回且正式表零写入。两种格式的 100 行输入均定位第 8、45、92 行三错，正式表快照未变。最近任务可打开两种终态；V006 样例应用 V007 数据回填后可查历史结果，文件名未记录、历史无法确认的缺项未显示。错误角色及跨范围请求被拒且无受限数据，Vite 同源登录、带 Bearer 的批次查询及 Nginx 内部路径隔离复验通过。

## 新版 M2 待办

**重复识别、核验及映射修订** · 从新版 M1 出口进入本批修订和核验。T082–T088 沿用既有编号，均须在正式页面路径取证。

- [x] T149 [REQ-02] [AC-23] [AC-27] [AC-30] [ARCH-03] [Phase 9] [Size: M] **既有行为回归** 编写同批映射修订和旧预览禁提测试。用 READY 和 REVIEW_REQUIRED 两种旧预览分别验证实质变更、重复保存同一选择、拒绝重复目标、过时 revision 和当前 revision 直接提交。
  - 依赖：T148。主要文件：`backend/data-service/src/test/java/com/yt/data/service/MappingRevisionTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingRevisionTest test`。完成判据：按 2026-12-08 裁决 A，关联 M1 历史红灯并记录两种旧预览的本版回归结果。来源：spec.md AC-23、AC-27、AC-30；plan.md §2 事务与并发、§3 REST 路由；db-design.md CONSTRAINT-14。
  - 历史红灯：T130 的 PUT mapping 预期 200/422/409，实际 405；T134 的待校验批次提交预期 409，实际 404。T131、T135 修复后通过。本次 JDK 8、独立 MySQL 8.4 首跑 MappingRevisionTest，READY、REVIEW_REQUIRED 两例均通过，0 跳过。

- [x] T150 [REQ-02] [AC-23] [AC-27] [AC-30] [ARCH-03] [Phase 9] [Size: M] **绿灯** 实质改映射时同事务递增 revision、撤销旧预览资格、清除失效示例并转为待校验，保留受控的比对材料。
  - 依赖：T149。主要文件：`backend/data-service/src/main/java/com/yt/data/service/MappingService.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportSubmitService.java`、`backend/data-service/src/main/java/com/yt/data/service/ImportBatchVisibility.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=MappingRevisionTest test`。完成判据：旧修订返回 BATCH_REVISION_CONFLICT，当前修订无预览返回 PREVIEW_REQUIRED；旧行结果不再公开；无实质变更及被拒保存不误废已有预览。来源：spec.md AC-23、AC-27、AC-30；plan.md §2 事务与并发、§3 REST 路由；db-design.md CONSTRAINT-14。
  - 实测：上述两例均验证重存和拒绝重复目标保留旧预览；实质修改递增一次修订、清除失效示例、隐藏旧行并保留内部比对材料。旧修订与当前修订提交分别返回 409 BATCH_REVISION_CONFLICT 和 PREVIEW_REQUIRED，正式人数和成功键保持原值。与 SaveMappingTest、MappedPreviewTest 联跑 32/32 通过，沿用现有实现。

- [x] T151 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-30] [ARCH-02] [ARCH-03] [Phase 9] [Size: M] **红灯** 编写重建预览时核验沿用测试。以真实 MySQL 逐项改变发布身份、逻辑行号、字段、旧值、拟更新值、出处，并设六项完全相同对照；仅出处变化、缺少可核对证据也各设一例。
  - 依赖：T150。主要文件：`backend/data-service/src/test/java/com/yt/data/service/RebuildConfirmationTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=RebuildConfirmationTest test`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-21、AC-22、AC-30；plan.md §2 事务与并发、§3 REST 路由；db-design.md CONSTRAINT-14。
  - JDK 8、独立 MySQL 8.4 实测 RebuildConfirmationTest 共 14 项，13 通过、1 项业务断言失败，0 错误、0 跳过。UNVERIFIABLE_PROVENANCE 在已核验后收窄来源展示许可，链接与出处均不可核对；同批实质改映射并重传后期望 REVIEW_REQUIRED，实际 READY。其余逐项差异、完全相同对照和写入失败回滚均通过。

- [x] T152 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-30] [ARCH-02] [ARCH-03] [Phase 9] [Size: M] **绿灯** 在同一批次替换旧行之前比较六项。出处比较含旧值证据和本行拟值的来源渠道、取得时间、来源编号、链接及出处说明。新预览、核验关联、状态与修订一次提交。
  - 依赖：T151。主要文件：`backend/data-service/src/main/java/com/yt/data/service/ImportPreviewService.java`、`backend/data-service/src/main/java/com/yt/data/service/ReviewPreview.java`、`backend/data-service/src/main/java/com/yt/data/mapper/ConfirmationMapper.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=RebuildConfirmationTest test`。完成判据：完全相同才保留原核验人、时间及依据；其他差异重新核验，未核验整批退回；故障回滚后原批次数据一致。来源：spec.md AC-19、AC-21、AC-22、AC-30；plan.md §2 事务与并发、§3 REST 路由；db-design.md CONSTRAINT-14。
  - 实测：经 2026-12-08 裁决 A，整组核验在范围锁和批次锁内逐项复核当前权限，拒绝前零写入。出处无法核对时重建预览转待核验；补齐其他字段保留原核验人及时间。补测首次 22 项中 3 项断言失败（含 T151 原红灯，另两项为受限依据被撤回、未改字段被署上新核验人），修复后与映射修订、核验 HTTP、重传预览和整批提交联跑 53/53 通过。

- [x] T082 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [AC-30] [ARCH-06] [Phase 9] [Size: M] **红灯** 编写核验及重建预览的前端契约测试。共读 confirmations、review-result 和新预览样例，验证 PUT 整组核验、submit 仅 revision、原结果重放、稳定行错误码和沿用的核验信息。
  - 依赖：T152。主要文件：`frontend/src/services/review.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-21、AC-22、AC-26、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：Vitest 首跑 6 项，整组核验的部分、补齐、撤回三项失败，批次 Service 尚无核验写入口。原结果重放、旧值与拟值精度、稳定行问题码的三项回归通过。

- [x] T083 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [AC-30] [ARCH-06] [Phase 9] [Size: M] **绿灯** 扩展批次 Service，把核验、重传预览后的字段差异和退回结果映射为页面模型。
  - 依赖：T082。主要文件：`frontend/src/services/imports.ts`、`frontend/src/api/types/imports.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：请求只发允许字段，旧/拟值无精度损失，响应能区分已沿用依据与待核验差异。来源：spec.md AC-19、AC-21、AC-22、AC-26、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：同组 6/6 通过，PUT 仅发送 revision 及行号、字段、依据；提交请求仅带 revision。共享样例保留核验人、时间和超出 JavaScript 安全整数范围的人数。

- [x] T084 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-23] [AC-30] [ARCH-07] [Phase 9] [Size: M] **红灯** 编写核验集合与冲突恢复测试。模拟部分保存、补齐、撤回、改映射、重新校验及响应丢失重试。分别验证 BATCH_REVISION_CONFLICT、PREVIEW_REQUIRED、PREVIEW_STALE。
  - 依赖：T083。主要文件：`frontend/src/stores/review.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-19、AC-21、AC-22、AC-23、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：Vitest 首跑 6 项均失败：缺少跨页核验保存、失效预览仍尝试提交、返回原成功批次时错误拒绝回执。

- [x] T085 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-23] [AC-30] [ARCH-07] [Phase 9] [Size: M] **绿灯** 按最新 revision 同步核验集合，旧页面刷新本批，待预览回本批重传，正式数据变化已退回时引导新批次。
  - 依赖：T084。主要文件：`frontend/src/stores/imports.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：失效预览不可提交；刷新后仅显示服务端认可的核验；原成功文件取得原批次。来源：spec.md AC-19、AC-21、AC-22、AC-23、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：核验请求按最新修订替换整组，保留其他分页的核验。响应丢失后可重试并打开原成功批次；修订冲突与待预览可回到当前批次，正式数据过期读取退回结果。与既有导入 Store 首次联跑 40/40 通过。另补测核验响应丢失：按旧修订重试返回冲突，重查后仅保留服务端认可的依据。

- [x] T086 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-23] [AC-26] [AC-30] [ARCH-07] [Phase 9] [Size: M] **红灯** 编写正式批次页逐字段核验测试。覆盖原出处、旧/拟值、部分核验/撤回、改映射重传后仅受影响项须补依据、同名提示及同批冲突关联行。
  - 依赖：T085。主要文件：`frontend/src/components/FieldConfirmations.test.ts`。
  - 验证：`pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：取得预期业务断言的失败输出，并保留输入与实际结果。来源：spec.md AC-20、AC-21、AC-22、AC-23、AC-26、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：正式路由组件测试首跑两项均失败。待核验批次未展示旧值、原核验人及依据，也没有整批提交入口。

- [x] T087 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-23] [AC-26] [AC-30] [ARCH-07] [Phase 9] [Size: M] **绿灯** 将核验组件接入正式批次页，以后端状态驱动更新、重查和提交，展示获准核验信息及出错字段。
  - 依赖：T086。主要文件：`frontend/src/components/FieldConfirmations.vue`、`frontend/src/pages/ImportBatchPage.vue`。
  - 验证：`pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：同一批次内能修正映射并完成重新核验；同批冲突显示全部关联行，未核验更新无法部分生效。来源：spec.md AC-20、AC-21、AC-22、AC-23、AC-26、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2。
  - 实测：批次页展示获准出处、旧值与拟更新值、核验人和时间；保存后重查当前页，清空依据可撤回。待核验批次明确提示提交将整批退回，退回页按行定位字段。正式路由组件用例通过，另由 T088 实测跨页面改映射重验和双格式冲突关联行。

- [x] T088 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [AC-30] [ARCH-10] [Phase 9] [Size: M] **出口** 从正式路由执行双格式重提、跨文件跳过、无标识及同名提示、字段核验、冲突退回和同批改映射重验。
  - 依赖：T148、T152、T087。主要文件：`frontend/tests/e2e/review-import.spec.ts`。
  - 验证：`pnpm --dir frontend exec playwright test tests/e2e/review-import.spec.ts`，逐案重置并比较批次 ID、依据、标识归属及正式库快照。完成判据：六项 AC 通过，旧空新有须核验，双标识分指不同发布整批退回；仅出处变化须重核，完全相同依据可沿用。来源：spec.md AC-19、AC-20、AC-21、AC-22、AC-26、AC-30；plan.md §3 页面与状态、前后端联动验证约束、§6 M2；plan.md §1 B3。
  - 实测：在一次性 Compose 项目以 HTTPS Nginx、真实网关、用户服务、数据服务和 MySQL 双库逐案重置验收。Playwright 执行 XLSX、UTF-8 CSV 各 9 项；最终复验 18/18 通过，耗时 59.1 秒。两种格式均核对成功文件原批次重放、跨文件跳过、无标识与同名提示、人数更新且空白学历保留、旧空新有核验、混合批次未核验整批退回，以及同批人数冲突和双标识分指两项已有发布。两页面交错核对旧修订 409，仅出处变化的行重核；相同差异在重建和补齐之后均保留原依据、核验人及时间。逐案对照发布、来源证据、标识归属、字段出处和成功文件键。开发验收使用合成账号、合成文件，网关使用测试限流配置。
  - 模块回归：data-service 的 Maven verify 成功，405 项中 401 通过，4 项上传链路及撤权测试因专用环境变量未启用而跳过。前端 Vitest 14 个文件共 208/208 通过，类型检查和生产构建通过。抽取双格式共用验收步骤后，独立环境中 M1 正式路由回归 3/3 通过。

## 新版 M3 待办

**并发、撤权与依赖故障验收** · 使用不同的一次性 Compose 验收环境或串行执行故障场景。真实库、内部授权和前端操作使用同一组可回查的批次标识。

- [x] T153 [REQ-02] [AC-19] [AC-23] [AC-30] [ARCH-03] [ARCH-10] [Phase 10] [Size: M] **集成验证** 在真实 MySQL 以双连接和同步点交错改映射、生成预览与旧修订提交。另测未命中标识并发出现、同文件并行、提交后响应丢失以及部分写入故障。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ConcurrentImportTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ConcurrentImportTest,PreviewStaleTest,ImportTransactionRollbackTest test`。完成判据：获胜事务及成功键只生效一次；旧 revision 刷新当前批次，真实快照过期则退回；数据库故障整笔回滚，重试保留正确结果。来源：spec.md AC-19、AC-23、AC-30；plan.md §2 事务与并发、§5 当前验收逐项映射；db-design.md §验收验证矩阵。
  - 本版实测：真实 MySQL 8.4、JDK 8，以上三类测试 17/17 通过，无跳过。两项新用例在实质改映射持锁期间分别等待旧修订重传或提交，观察到 InnoDB 行锁等待；锁释放后均返回 BATCH_REVISION_CONFLICT，批次处于待校验，修订只增一次，正式发布和成功键均为零。其余用例覆盖同文件竞争、响应丢失、标识新增命中、部分写入失败回滚和重试。 首轮两个新增用例未观察到锁等待，核对后发现测试上下文未加载映射服务的注解事务；补齐与正式入口一致的事务配置后通过。

- [x] T154 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-30] [ARCH-02] [ARCH-04] [Phase 10] [Size: M] **集成验证** 用真实用户服务、两库和独立会话，在映射读取、保存、重传、核验与提交前撤角色/范围/来源用途；包括尚无可见行、混合来源与授权依赖超时。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/security/RevokedPermissionTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=RevokedPermissionTest test`，核对状态码、回执、分页总数、revision 和正式库快照。完成判据：无结果行的工作批次仅获准创建人可进；来源撤销按范围锁排序。拒绝无受限元数据、示例或行泄露；权限服务故障 503 且零写入。来源：spec.md AC-24、AC-25、AC-27、AC-30；plan.md §2 事务与并发、§4 数据保护、§6 M3；db-design.md CONSTRAINT-12/14。
  - 本版实测：RevokedPermissionTest 10/10 通过，无跳过。两个独立登录会话验证待映射批次只有创建人可读，待校验时重传在锁内再查授权。角色、账号或范围撤销后，映射读写、重传、核验、提交和查询均拒绝，回执不带批次标识。混合来源撤销其一后分页总数仅 1，受限示例消失；重传及提交返回 403，修订和正式库快照均保持原值。两种来源锁顺序及授权断连、超时分别复验。

- [x] T155 [REQ-01] [REQ-02] [AC-24] [AC-25] [AC-27] [AC-29] [ARCH-02] [ARCH-09] [Phase 10] [Size: M] **集成验证** 用双格式隐私样本贯穿映射示例、错文件、超限及中断重传、改映射、正常提交，检查表、事务失败路径、日志、暂存卷及响应。
  - 依赖：T088。主要文件：`backend/data-service/src/test/java/com/yt/data/service/ImportPrivacyTest.java`、`backend/data-service/src/test/java/com/yt/data/parse/UploadRetentionTest.java`。
  - 验证：`./backend/mvnw -f backend/pom.xml -pl data-service -Dtest=ImportPrivacyTest,UploadRetentionTest test`，扫描合成联系标记并核对许可字段正例。完成判据：受限文本无持久留存或展示；过期示例清除，隐藏字段未误报缺项；中断释放临时文件，允许展示的技能及出处仍可核对。来源：spec.md AC-24、AC-25、AC-27、AC-29；plan.md §2 事务与并发、§4 数据保护、§6 M3；db-design.md CONSTRAINT-12/14。
  - 本版实测：ImportPrivacyTest 两种格式均通过，UploadRetentionTest 五项通过，ImportRequestTraceTest 一项通过。旧测试首次把“已上传”当作“已预览”而失败；迁移到保存映射和重传原文件后验证了隐私示例、错文件、字段改映射与示例清除、超限及中断重传、撤权和正常提交。检查含列映射的数据库快照、拒绝回执、受控日志和临时卷，合成联系标记未检出，获准技能、出处可核对，隐藏的薪资不列为缺项。

- [x] T109 [REQ-01] [REQ-02] [AC-19] [AC-23] [AC-24] [AC-25] [AC-30] [ARCH-10] [Phase 10] [Size: M] **出口** 从正式 /scopes/:scopeId/imports 经 Nginx 和真实三服务执行双会话映射与提交竞争、正式数据变化、撤权、权限服务及 Redis 故障、429 限流、响应丢失与隐私样本。
  - 依赖：T153、T154、T155。主要文件：`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：`pnpm --dir frontend exec playwright test tests/e2e/import-failures.spec.ts`，结合请求 ID、页面提示、受控日志和数据库快照取证。完成判据：三项 M3 AC 通过；用户可分别刷新、重选原文件、同批重验或新建批次，故障后可恢复，重试仅生效一次。来源：spec.md AC-19、AC-23、AC-24、AC-25、AC-30；plan.md §3 前后端联动验证约束、§6 M3。
  - 本版实测：正式路由经 HTTPS Nginx、真实网关、用户服务、数据服务运行，XLSX 与 UTF-8 CSV 各 5 项，10/10 通过（53 秒）。同文件双会话竞争返回相同成功批次；旧修订刷新后能重选原文件，相关正式数据变化须新建批次。撤权 403、依赖超时 503、令牌桶耗尽 429 均无正式写入，恢复后丢弃成功回执再提交，发布、出处和成功键只生效一次。浏览器逐案比对请求标识、网关日志与库快照。最终全量回归中批次 510 的 409 请求为 81029074-0bc2-41bb-8d41-07be1f96dc14，权限服务超时 503 为 d7dfa55a-cdbd-4031-851b-2d2fb5ea7b3b，Redis 超时 503 为 27234317-f6de-48ec-b98f-351df34ded6d，429 为 eff63cb6-9e9b-4c55-a984-75f7ebc4b9e1。

- [x] T110 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-24] [AC-25] [AC-26] [AC-27] [AC-28] [AC-29] [AC-30] [AC-31] [ARCH-10] [Phase 10] [Size: M] **回归** 回归全部 15 项 AC。按格式逐项登记，AC-27 另列标准与异名表头的四组结果。每次重置两库、权限、限流和故障条件，停用 AI 及课程服务。
  - 依赖：T109。主要文件：`frontend/tests/e2e/manual-import.spec.ts`、`frontend/tests/e2e/review-import.spec.ts`、`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：宿主机执行 `./backend/mvnw -f backend/pom.xml verify`、`pnpm --dir frontend install --frozen-lockfile`、`pnpm --dir frontend run typecheck`、`pnpm --dir frontend exec vitest run`、`pnpm --dir frontend run build`、`pnpm --dir frontend exec playwright test`。完成判据：15 项各有 XLSX 和 UTF-8 CSV 证据，AC-27 的四份输入可独立复现；比较校验、拟提交变更和正式值，生成的 ID 与时间按业务语义比较。来源：spec.md AC-02、AC-18、AC-19、AC-20、AC-21、AC-22、AC-23、AC-24、AC-25、AC-26、AC-27、AC-28、AC-29、AC-30、AC-31；plan.md §5 当前验收逐项映射、§6 M1–M3；db-design.md §验收验证矩阵。
  - 后端全量：宿主机 Maven Wrapper 按上述 verify 命令完成，网关 94/94、用户服务 105/105、数据服务 421/421，合计 620/620，0 失败、0 错误、0 跳过。合成隐私字段也进入重复键、锁超时及死锁三种部分写入回滚用例，快照与重试结果均未留存联系标记。前端锁文件安装、类型检查、生产构建均通过，Vitest 14 个文件、208/208。
  - AC-27 四组独立重置输入：standard.xlsx、aliases.xlsx、standard.csv、aliases.csv 均拟新增 4 条并正式新增 4 条。按行比较映射示例、业务字段、获准出处和行处理结果；成功回执指向各自批次，实测 15 项逐格式结论见下表。
  - 浏览器全量：按本项 Playwright 命令从正式入口运行 32/32 通过（2.3 分钟）。T148 的正反例与历史查询共 4 项，其中已映射来源渠道但第 3 行缺值分别以 XLSX、CSV 实测；T088 两种格式各 9 项；T109 两种格式各 5 项。

- [x] T111 [ARCH-10] [Phase 10] [Size: S] **交付核对** 记录各任务红绿灯、V006 升级、三次新版出口和完整回归的证据，逐项登记实际工具版本、命令结果和 B1–B5 生产限制。
  - 依赖：T110。主要文件：`tasks.md`。
  - 验证：执行 `git diff --check`，复核当前矩阵的 15 项 AC、双格式报告、AC-27 四组结果与迁移前后快照。完成判据：每个新勾选均有本版证据；历史验收、离线演示与正式新版结果可分别回查。来源：plan.md §1 Spec 审查、§5 当前验收逐项映射、§6 端到端里程碑。
  - 本版迁移复验：LegacyBatchFixtureTest 1/1、MappingMigrationTest 2/2 通过；分别从空库和带历史批次的 V006 库应用 V007。历史成功、退回的发布与行结果可回查；两个旧工作批次失去预览提交资格，使用旧修订实际更新 0 行。T148、T088 的历史出口记录保留在各自任务，本版复验见 T110。
  - 工具版本：宿主 OpenJDK 1.8.0_514、Maven Wrapper 3.9.16；三个服务使用 Temurin 8 JRE 镜像（网关实测 1.8.0_512）。Node 24.22.3、pnpm 12.22.0、Vitest 4.1.12、Playwright 1.65.1、Vite 8.3.8；Docker Engine 29.10.1、Compose 5.8.1、MySQL 8.4.13、Redis 7.4.11、Nacos 2.5.5、Nginx 1.31.8。
  - 复跑条件：M3 使用独立的 `forcast-m3-*` 项目，设置 `M3_COMPOSE_PROJECT`、本机 HTTPS 的 `PLAYWRIGHT_BASE_URL` 和指向同一网关的 `M1_VITE_URL`。沿用 T148 的合成账号与哈希，浏览器套件串行运行，按场景重置两库、授权及 Redis。后端启用双库、真实 Nacos、Redis、mTLS 授权、健康探针和上传链路的测试变量。用户 Mapper 测试从空用户库开始，进入数据服务模块时装载合成账号。只启动网关、用户和数据三个业务服务。
  - 生产限制：B1 仍须学校逐来源确认取得、留存、展示与脱敏；B2 仍须确认生产身份、重叠范围归属和在途撤权口径；B3 的真实样本、标识及已有发布合并仍待评审；B4 的容量、可用性、预览时限、清理和审计期限尚待量化；B5 的生产 JDK 发行版及 Spring 支持、补丁来源待确认。见下方“后续／待确认”。
  - 最终核对：15 项 AC 均有 XLSX 和 UTF-8 CSV 结果，AC-27 四组输入可独立重跑。整库 `git diff --check` 通过；为通过此项仅清除 `forcast_prompt.md` 末尾一行多余空白。新版 M3 六项完成，业务规则、接口契约和技术方案均沿用既有规格与计划，spec.md、plan.md 无需更新文档。

## 后端审查修复

- [x] T156 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-21] [AC-23] [AC-24] [AC-25] [AC-28] [AC-30] 修复导入、核验和招聘发布列表的六项审查发现。
  - 导入预览按旧值的实际出处检查留存权限。缺失工作簿部件及双格式必填字段全为空白时返回 422。提交遇到正式记录已变化时，优先返回 409 并作废旧预览。
  - 人工核验依据含合成样本的独立联系行时，整组返回 422 并指出行和字段。既有受限依据在查询时隐藏，提交前须更正，重建预览时重新核验。
  - 发布列表以同一字段可见性条件计数和分页，再批量读取当页出处。回归覆盖跨来源字段、无显式出处的历史字段、越界页及单页 SQL 查询次数。
  - 修复前，受限核验依据被接受，损坏工作簿返回 500，范围内发布数增加时单页查询次数上升。修复后在独立 MySQL 8.4 和网关服务栈运行 `./backend/mvnw -o -f backend/pom.xml -pl data-service verify`，431/431 通过，0 跳过。

## 验收追踪矩阵

以下各项按新版契约复验。「红灯 → 实现」给出代表性任务，旧编号的已交付行为由所列新版出口再次验证。

| 规格 | 可核对的结果 | 红灯 → 实现 | 新版出口 | XLSX 本版实测 | UTF-8 CSV 本版实测 |
| --- | --- | --- | --- | --- | --- |
| AC-02 | 两种格式、两种表头的校验、拟提交变更、正式值及出处等价，人数和日期可为未知 | T116 → T117、T136 → T137 | T148、T110 | 标准、异名各新增 4 条 | 标准、异名各新增 4 条 |
| AC-18 | 百行三错定位到行与字段且零正式写入 | T132 → T133、T134 → T135 | T148、T110 | 100 行中第 8、45、92 行报错，零写入 | 100 行中第 8、45、92 行报错，零写入 |
| AC-19 | 同范围成功文件返回原结果，另文件同发布跳过 | T126 → T127、T082 → T083 | T088、T110 | 双会话返回同批次，重试后只有一个成功键 | 双会话返回同批次，重试后只有一个成功键 |
| AC-20 | 缺标识有出处可导入，同名不同标识仅告警 | T062 → T063、T086 → T087 | T088、T110 | 无标识有出处可导入，同名异标提示 | 无标识有出处可导入，同名异标提示 |
| AC-21 | 确认字段及依据可查，空白学历保留 | T151 → T152、T086 → T087 | T088、T110 | 人数更正、旧空新有均核验，空白学历保留 | 人数更正、旧空新有均核验，空白学历保留 |
| AC-22 | 有效新增与未核验更新整批退回，定位待核验字段 | T076 → T077、T086 → T087 | T088、T110 | 混合批次整批退回 | 混合批次整批退回 |
| AC-23 | 相关正式数据变化退回，旧页面修订冲突可刷新 | T089 → T090、T084 → T085 | T109、T110 | 标识新增命中后 409，新批次可提交 | 标识新增命中后 409，新批次可提交 |
| AC-24 | 留存、重传及示例均按用途裁剪，临时文件清除 | T128 → T129、T136 → T137 | T109、T110 | 联系标记无留存，技能及出处可核对 | 联系标记无留存，技能及出处可核对 |
| AC-25 | 从模板到结果逐次判权，无可见行的活动批次按当前创建人授权开放 | T120 → T121、T128 → T129 | T109、T110 | 撤权 403 无写入，授权服务超时 503 可恢复 | 撤权 403 无写入，授权服务超时 503 可恢复 |
| AC-26 | 同批内容冲突或双标识冲突整批退回，保留原发布 | T064 → T065、T086 → T087 | T088、T110 | 同批冲突及双标识分指均退回 | 同批冲突及双标识分指均退回 |
| AC-27 | 四次独立等价；重名按位置区分，重复非空目标拒绝且可纠正 | T118 → T119、T130 → T131、T146 → T147 | T148、T110 | 标准、异名两组独立映射均通过 | 标准、异名两组独立映射均通过 |
| AC-28 | 缺必要映射可修正，已映射行缺值整批退回 | T132 → T133、T134 → T135 | T148、T110 | 缺映射可修正，缺值整批退回 | 缺映射可修正，缺值整批退回 |
| AC-29 | 仅列真实且允许展示的四项分析缺项，通过入库校验即可提交 | T132 → T133、T136 → T137 | T148、T110 | 获准缺项与入库校验独立 | 获准缺项与入库校验独立 |
| AC-30 | 旧预览禁提，六项可核对且完全一致方可沿用核验 | T149 → T150、T151 → T152、T084 → T085 | T088、T110 | 旧修订不能提交，仅出处变化的行重核 | 旧修订不能提交，仅出处变化的行重核 |
| AC-31 | 最近任务展示文件名、标识、时间、状态及两种终态的行结果 | T138 → T139、T144 → T145 | T148、T110 | 最近任务可查成功与退回明细 | 最近任务可查成功与退回明细 |

### T110 人工导入 E2E 独立复验（2026-12-08）

测试提交 `c5c85579fb70c1dbb91c9e951f0dc7923ecffe26` 直接基于 `077ed39`，变更限于三个正式导入 Playwright 测试文件、共用 helper 和一份合成样本。在干净工作树从源码构建网关、用户服务、数据服务及前端，并核对容器实际挂载了该工作树的产物。

| 测试文件 | 通过 / 收集 | 验证内容 |
| --- | --- | --- |
| `manual-import.spec.ts` | 14 / 14 | 四组格式与表头等价、百行三错、重复目标、分析缺项、权限及最近任务 |
| `review-import.spec.ts` | 20 / 20 | 发布识别、字段核验、整批退回、另一会话更新已有发布、改映射后重验 |
| `import-failures.spec.ts` | 10 / 10 | 并发提交、预览过期、撤权、隐私展示、依赖故障与回执丢失 |

本轮覆盖 AC-02、AC-18 至 AC-31，共 15 项。44 项全部通过，耗时 2 分 39 秒，0 跳过、0 重试。AC-23 在 XLSX 和 UTF-8 CSV 下均验证了另一会话先把人数从 3 改为 4 后，拟改为 5 的旧预览返回 `409 PREVIEW_STALE`，正式人数仍为 4。AC-27 在两种格式下均验证了重复目标返回 `422 DUPLICATE_TARGET_MAPPING` 后，原映射和修订号保留，原预览仍可提交。本轮结果支持这 5 个文件独立交付。

构建命令在该提交的干净工作树根目录执行。本次使用 JDK 8、Node 24、pnpm 12 和本机依赖缓存。

```bash
./backend/mvnw -o -f backend/pom.xml -DskipTests package
pnpm --dir frontend install --offline --frozen-lockfile
pnpm --dir frontend run typecheck
pnpm --dir frontend run build
```

按 T111 的复跑条件使用独立 `forcast-m3-*` Compose 项目及合成账号。初始化 Nacos 配置、用户库 V001 和数据服务库至 V007，启动 Nginx 与三个业务服务。将 `PLAYWRIGHT_BASE_URL` 指向本机 Nginx HTTPS 入口，`M1_VITE_URL` 指向同一网关的本机 Vite 入口。导出 `M3_COMPOSE_PROJECT`、Compose 环境、合成账号密码与哈希后运行以下命令。

```bash
pnpm --dir frontend exec playwright test \
  tests/e2e/manual-import.spec.ts tests/e2e/review-import.spec.ts \
  tests/e2e/import-failures.spec.ts --workers=1 --retries=0
```

## 后续／待确认

| 来源 | 本次合成验收口径与后续决策 |
| --- | --- |
| B1 · O-01/O-02 | 使用固定的合成来源、授权及字段投影。学校确认真实来源的取得、留存、展示、脱敏和证据规则，并以获准实际样本单独验收后，方可启用该来源。 |
| B2 · O-01/O-04 | 合成验收使用独立范围与预置账号，按锁内最终权限检查判定当前事务准入。生产身份、重叠范围内的发布归属、跨服务撤权与在途提交的先后仍待确认。 |
| B3 · O-02 | 合成模板采用计划规定的时间及标识匹配格式。旧空新有须核验、双标识指向不同既有发布须整批退回，已纳入 新版 M2；真实文件格式和已有发布间合并另行评审。 |
| B4 · O-05 | 合成环境使用有界同步解析。正式数据变化使预览过期，实质改映射使本批进入待校验。生产容量、吞吐、可用性、额外预览时限、留存清理与幂等记录衔接、审计事件及期限待量化。 |
| B5 | 用实际 JDK 8 验证合成构建及运行。投产前确认 JDK 发行版、Spring 支持和补丁来源，再验证实际投产依赖。 |
| 后续业务 | 定期接入、统计与趋势、AI 抽取与复核、课程维护与审批、完整账户管理和审计按后续 AC-01、AC-03 至 AC-17 另行排期。RocketMQ、XXL-Job、对象存储随相应需求接入。 |

七个业务主页的正式排期以规格范围为准。登录为公共入口。

| 主页 | 正式交付边界 |
| --- | --- |
| 数据导入与分析 | 本期交付人工导入和结果查询。JSON 接入与自动分析属后续。 |
| 系统管理 | 本期涉及导入所需的会话和授权。完整账户、审计、来源及模型配置属后续。 |
| 产业数据看板 | 后续 REQ-04。AI 协作岗位判定与占比口径待 O-02 确认。 |
| 岗位与技能分析 | 后续 REQ-04/05。原始标签和标准映射的样例见下。 |
| 课程与技能点 | 后续 REQ-06/07，沿用审批规则。 |
| 专业调整建议 | 候选 SCN-05，采纳流转、责任人与阶段待 O-06 确认。 |
| 报告与成果 | 候选 SCN-06，发布责任、可见范围和下载权限待 O-07 确认。 |

提示词用于准备后续合成验收样例，模型选型与授权见 O-01/O-03。本期使用同名预填与人工映射；原型中的 AI 语义匹配和置信度仅属离线演示。[提示词](./forcast_prompt.md) · [七个业务主页对照](./spec.md#七个业务主页对照)

| 后续提示词 | 需保留的验收语义 |
| --- | --- |
| 岗位原始标签 | 保留岗位 ID、原词、类型和含限定词的连续原文。正文缺失与有效正文抽取无结果分别记录。 |
| 标准标签映射 | 按岗位上下文匹配已确认字典。唯一对应时 ID 和名称成对返回，歧义或依据不足标为“待复核”，两项为 null。 |
| AI 协作岗位 | 保留岗位 ID、status 和原文证据。“有协作要求”取 1，“未见协作要求”及“待核实”取 0；后两者由状态区分。 |

依据为 [规格中的风险与待确认项](./spec.md#风险假设与待确认项)、[计划的缺口与解除条件](./plan.md#spec-审查) 和 [后续验收追踪](./plan.md#后续验收追踪)。

## 独立原型补充任务

下列完成标记仅适用于提交 `2ca239d` 的[离线原型验收](design-qa.md)。正式 Vue 的核验服务接入 T083、批次交互 T087 和双格式验收 T088 已完成，证据见新版 M2，完整浏览器回归与交付核对见 T109–T111。[接口与任务对照](prototype-interface-review.md)

- [x] P-AI-01 管理员编辑、切换演示模型，验证新结果采用当前模型、历史结果保留原配置。
- [x] P-AI-02 五角色按授权对象发起分析并回查结果，通过真实浏览器直接打开 HTML 验证角色隔离和会话恢复。

## 正式工作台

- [x] T157 按 AC-32 接入正式工作台，验证首页、范围授权、业务导航与移动端。
  验证记录：前端类型检查、生产构建、209 项 Vitest 通过。通过本地 HTTPS 正式账号实测两项分页接口返回 200，批次详情在重新登录后保留查询参数和锚点，390px 视口可通过侧栏进入导入页。

## 正式八页业务增量

- [x] T158（AC-33）正式登录布局、角色导航与人工导入闭环，验证深链接、刷新及实际数据库结果。
  验收记录（2026-12-08）：隔离 HTTPS 网关、真实用户服务和 MySQL。教师 1440、768、390px 从导入深链接重登均回到本人看板，没有导入请求。教师和跨范围分析员的上传、批次及发布请求返回 403。分析员两种格式的逐字段核验、提交、出处回查通过，旧修订重核场景中 MySQL 两条发布分别为 5 人本科、3 人本科。类型检查、构建与 211 项单测通过。原有 46 项浏览器用例首轮 45 项通过，1 项因浏览器网络切换未进入登录页，隔离环境重跑通过。新增 3 项教师视口检查全部通过。
- [x] T159（AC-34）按范围和来源用途实现全量聚合、趋势、岗位查询与证据下钻，按已知数据对账。
  验收记录（2026-12-08）：正式 HTTPS 工作区导入 4 条，已知需求人数 900719925474099312345，人数缺失 3 条；限定 2026-11 后为 2 条发布、1 条缺人数。分页大小 1 不改变汇总；区域、未经审核岗位族、已确认技能、证据下钻、教学字段授权收紧和跨范围 403 通过。桌面、平板与手机视口检查通过。51 项浏览器回归通过；扩充筛选断言后两项 AC-34 单独复跑通过。前端 211 项单测通过。MySQL 8.4 与 Java 8 后端回归执行 591 项通过，另有 7 项环境条件用例跳过。V008 教学字段使用不可见列，既有位置式导入 SQL 回归通过。
- [x] T160（AC-35）五角色授权管理、标签、来源用途、审计及模型任务，以真实获准端点验证推理与历史。
  验收记录：隔离网关和真实数据库上 55 项浏览器回归通过。五类账号分别验证授权写入、拒绝和审计；真实 TokEasy 推理仅收到获准的技能字段，保存了服务商返回的模型标识。分析员重新登录后可查询同一任务。单独移除运行密钥复跑 1 项通过，失败原因可回查，随后恢复配置。
- [x] T161（AC-36）建议裁决、课程待办与跨会话审批，验证退回、重提、版本生效及审计。
  创建建议回归：提交不可引用的发布编号时，错误定位到表单，保留标题、内容及已读取的统计。30443 实测编号 111 返回 404，表单仍能改选已引用的依据。前端回归另验证更正编号、提交成功及刷新统计。
  验收记录：独立教师与负责人会话在正式页面完成提交与批准；另一组请求依次记录教师 10102 提交、负责人 20103 退回、教师重提、负责人批准（草稿版本 2–5），生效版本为 1。审计员在管理页可回查审批理由。停止课程服务后教师查询返回 503，恢复后返回 200。
- [x] T162（AC-37）报告编制审核、校内发布、PDF 下载与台账导出，验证范围与发布权限。
  验收记录：报告退回重提、同版本并发发布 200/409、未发布文件不可下载、发布稿跨会话下载通过。正式页面发布后 MySQL 回查 PUBLISHED、版本 3、编制人 10101、审核人 20103；下载的 A4 PDF 可提取中文正文，CSV 的版本、审核人、岗位依据与报告一致。
- [x] T163 联调运行说明、八页验收矩阵、各阶段导入回归及桌面和平板手机走查。
  验收记录：57 项浏览器回归通过，补充报告退回重提和隔离样本重置后复跑 2 项通过。前端类型检查、生产构建及 211 项单测通过。八页分别通过 1440、768、390px 视口检查。独立源码目录、JDK 8 和 MySQL 8.4 上运行后端测试共 598 项，591 项通过，7 项按测试条件跳过。五个独立密码的合成账号已从正式接口登录；本地联调数据保留可供复查。[运行说明与八页矩阵](deploy/workspace-acceptance.md)。

## 后续验收增量

- [x] T164（AC-10、AC-35）登录与操作审计翻页、模型历史追溯。
- [x] T165（AC-12、AC-34）岗位明细疑似重复标记和按已核实发布计算的 AI 协同岗位占比。
- [x] T166（AC-05、AC-11）带原文依据的结构化抽取、成功无结果、重试和候选批量复核。
- [ ] T167（AC-06、AC-07、AC-08、AC-16）课程覆盖证据核实、依据分权展示、获准的 AI 草稿与审批。实现及合成契约验收完成，课程生成的真实成功回执待补。
- [x] T168（AC-03、AC-04、AC-13、AC-17）合成来源定期接入、暂停恢复及跨渠道对账。AC-15 真实来源另行按渠道核验。

本轮隔离验收使用独立的 HTTPS 网关、MySQL 和 Redis。AC-35 的真实技能抽取返回服务商模型标识，候选经复核后进入正式统计。AC-11 使用受控响应验证初次 503 后成功无候选、两次 503 后留存失败原因、403 直接失败。AC-13/17 在本地合成来源逐一模拟 401、403、429，验证暂停、恢复及缺数期间。AC-06/07/16 通过教师页面核实课程覆盖，并检查负责人原始链接用途与教学撤权后的投影。

真实抽取使用获准的合成技能字段，服务商回传模型 `deepseek-v4.1-flash-1017`，生成 1 条有原文依据的候选。独立候选池用例另验证批量确认两条同义候选后，第三条不同语义的候选继续待复核。课程生成首次真实调用遇到超时。已分别校准模型、服务、网关和 Nginx 等待时间，课程每次操作只请求模型一次。独立栈以延迟 34 秒的合成响应验证生成、提交、批准和新版本授权失效。

本轮回归（2026-12-09）：前端 218 项单测通过，类型检查与生产构建通过。后端 599 项通过、7 项按环境条件跳过。Playwright 共枚举 73 项，独立无密钥栈单 worker 全量运行时 70 项通过、2 项真实模型场景按开关跳过，随后新增的课程草稿 UI 契约用例单独通过。测试栈提高了请求突发容量，网关 429 与恢复另有专门回归。共享 30443 保留原部署。

## 多工作表 Excel 导入

- [x] T169 实现 AC-38 的上传选表、映射、重传及分表判重，验证历史单表兼容。
  验证：独立 MySQL 8.4 中两张表分别提交，重选各自返回原批次。后端选定测试 16 项、前端 219 项均通过；本机 HTTPS 实测上传后列出两张表，可选择第二张。

- [x] T170 按 AC-39 验证首次上传和历史批次重选文件的临时表头，核对文件摘要及持久化边界。
  已验证：221 项前端测试通过；本机 HTTPS 在批次 324 选择第二张表后显示自定义列名，重新登录并重选同一文件后恢复。该列 source_name 仍为 NULL。批次 323 使用创建账号重选其他文件时得到文件不匹配提示。

- [x] T171 实现 AC-40 来源补录和五步导入，验证补空、权限与模型结果回查。
  通过本机 HTTPS 合成批次 326 验证补录来源渠道和取得时间、逐行出处优先、预览、提交、模型真实推理及重新登录回查；模型返回 SQL 与 Python，岗位类别依据不足。前端类型检查、221 项 Vitest 和后端 ImportRowValidatorTest 通过。
  2026-12-10 复核：按四态参考图重做正式导入工作区。223 项前端单测、类型检查、生产构建与 AI 服务 5 项测试通过。浏览器以合成响应验证完整流程和结果下载，语义标签保留获准原词，同一发布内的同义标签按一次统计。
  映射页按最新要求移除整表来源补录。浏览器确认预览请求仅含 file、revision，223 项前端测试、类型检查及构建通过。用合成批次 326 经当前网关发起真实分析，配置版本 6 的 deepseek-v4.1-flash 返回 SQL、Python，任务 9 可回查。另以新版提示词直测同一供应商，首次超时，重试返回 K8s → Kubernetes；当时运行的批次服务仍返回旧版原词列表。
  本地 AI 服务升级后，经网关重新分析合成批次 326。任务 10 使用配置版本 6，4.4 秒成功返回 SQL、Python 两组原词与建议标签，随后按请求编号回查一致。
  批次分析修复复核：模拟下游延迟 31 秒，分析 POST 成功返回。前端在 503 后按原请求编号回查运行中的任务，手动重试只提交已失败岗位。模型回复测试覆盖空正文、截断、字段缺失、类型错误及合法空技能数组。227 项前端测试、99 项 AI 与网关相关测试通过。批次 344 实际模型重试由用户手动触发。
  截断修复复核：当前 deepseek-v4.1-flash 的批次标签请求使用 4096 个输出 token，截断后在同一任务内以 8192 重试一次；上传预匹配单次使用 8192。两条路径均使用非思考模式。15 项 AI 服务测试通过，已部署的匹配接口用合成安全测试及室内设计描述得到 Python、Linux、SQL、AutoCAD、Revit 等原词标签。
  批次 346 原词校验回归（AC-11、AC-40）：模型正常结束但原词无法定位、标签与原词不对应时，在同一任务的重试额度内反馈校验原因。第二次返回仍须逐词核对。新增用例分别验证纠正成功和再次失败。共享 30443 通过分析接口回查任务 92，13 个技能原词均能在该发布的获准输入中定位。
- [x] T172 按 AC-40 在上传或保存映射后自动请求技能语义标签，验证授权投影、失败重试和实际模型响应。
  本机 HTTPS 浏览器验收：批次 334 上传后返回 K8s → Kubernetes，批次 335 保存自定义技能列映射后返回 PostgreSQL → PostgreSQL。两次调用均在校验和提交前完成。224 项前端测试和 88 项相关后端测试通过；数据服务全量测试仍受测试库连接配置及旧迁移缺少 sheet_index 影响。

- [x] T173 验证 AC-40 无来源文件校验、描述标签匹配及正式提交隔离。
  本地 HTTPS 合成批次 337 仅含企业名称、岗位名称和职位描述。上传后真实模型返回 K8s → Kubernetes 和 SQL → SQL，校验正确定位第 3 行缺少企业名称，直接提交返回 409。225 项前端测试及 52 项相关后端测试通过。

- [x] T174 按 AC-28、AC-40 验证缺少来源信息的文件正式入库并回查，固定浏览器入口。
  AC-24 回归：文件岗位描述保留新媒体职责中的微信业务用语，继续过滤联系方式，并剔除行尾标注的上班地址。使用批次 346 原文件离线复查，第 5 行保留 480 字原文。本次修复适用于后续导入。
  本机 HTTPS 30443 验收：批次 340 两条无来源记录正式入库并回查；批次 341 混合来源两行在缺少取得时间和链接/出处时均成功入库。225 项前端测试和 96 项相关后端测试通过。

T159 / T166 业务工作区复核：候选技能 GET 返回 200 和空列表，HTTPS 页面可正常展开；空选择 PUT 返回 400。按验收文件内容摘要排除 321、326、340、341 四批共 9 条样例。范围 101 的看板与三页明细逐条核对，实际导入 55 条、缺人数 55 条、已知人数合计 0。48 项相关后端测试通过，包含混合来源的字段统计。

- [x] T175（AC-41、AC-36）重做课程与技能点工作区，接通课程体系、直接建课草稿、大纲导出及教学标签同步，回归历史课程审批。

  验收记录：在独立 HTTPS 网关、课程服务与 MySQL 上，通过浏览器新建体系、创建草稿、补充技能点与单元、提交并以独立负责人会话批准。下载文件含体系版本、课程属性、大纲、技能点与课时。重复同步保持 5 个去重标签，撤回教学字段授权后读取为空。历史课程审批页面专项回归通过。

- [x] T176（AC-42、AC-10、AC-35）重构系统管理四个页签与模型弹窗，接入账号创建、加密模型凭据与主备切换，在 30443 验证。
  AC-42 列表入口复核：管理员从账号列表右上角新增账号，在共享 30443 临时范围验证了列表刷新和新教师账号独立登录，验收账号与范围已清理。

  30443 验收通过。临时授权范围内通过浏览器创建账号并用初始密码登录，新增和合并标签，配置定期来源并加入同步队列，新增主备模型、保存路由与预算、回查审计。已清理临时范围。独立 MySQL 与模拟提供方覆盖连续失败切换、用量记录与凭据密文。管理员和审计员连续两次从报告页进入系统管理，会话有效。

- [x] T177（AC-34）对照产业数据看板原型调整信息密度，按可见工作城市展示分布，区分原文技能与已确认技能，并回归真实缺数和下钻。
  下拉筛选复核：30443 范围 101 实测上海、广告/公关/会展、未经审核岗位族组合得到 2 条，明细一致。2025-01 筛选为 5 条，恢复全部为 65 条。无匹配组合仍可选择其他行业和城市。

  30443 共享范围 101 浏览器验证：55 条可见发布按工作城市分为上海 30 条、北京 25 条。原文词库匹配与已确认技能分别计数。上海下钻、清除筛选、前五条岗位证据链接、数据质量报告下载及 390 像素视口通过。

- [x] T178（AC-32）统一七个导航模块的工作区和共用组件尺寸，验证同一视口内切页、移动抽屉与内容溢出。

  共享 30443 已逐项点击七个模块，在 1440、1024、768、390、320px 五种视口核对侧栏、顶栏、内容左边距、页标题、按钮和指标卡。各视口内跨页尺寸一致，未见整页横向溢出。

- [x] T179（AC-24、AC-27、AC-29）导入预填岗位职责和任职要求，预览逐行提示缺少正文。CSV 与 XLSX 回归覆盖别名、联系方式清理和原表行号，前端回归覆盖混合行和继续提交。共享 30443 浏览器回查批次 353，第 2 至 6 行均显示正文提示。
