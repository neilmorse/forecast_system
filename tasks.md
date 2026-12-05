# 人才智库系统 · 人工导入实施任务

## 预检报告

| 检查项 | 结论 |
| --- | --- |
| 一致性 | 当前范围为 SCN-01 中 REQ-01、REQ-02 的人工导入链路。规格与计划的当前验收均为 AC-02、AC-18 至 AC-26，共 10 项。登录与最小授权服务于本次导入，完整账户管理及审计另行排期。 |
| 技术栈 | 实际 JDK 8、Maven 3.9.16 Wrapper、Spring Boot 2.7.18、Spring Cloud 2021.0.9、Gateway 3.1.9/WebFlux、业务服务 Spring MVC/Security、MyBatis、MapStruct、MySQL 8.4/InnoDB、Nacos、Redis、POI 和 Commons CSV。前端为 Node 24.x、pnpm 12.22.0、Vue 3、Vite 8、TypeScript、Pinia、Nginx。测试使用 JUnit 5、Mockito 4、MockMvc、WebTestClient、Vitest、Vue Test Utils 和 Playwright。版本锁定以计划 §6 为准。 |
| 项目根 | `/home/neil/Projects/forcast_system`。以下路径均相对于该目录。 |
| 文件归属 | 三个后端分别在 `backend/gateway-service/`、`backend/user-service/`、`backend/data-service/`。前端在 `frontend/`，传输类型在 `frontend/src/api/types/`，HTTP Mock 在 `frontend/tests/mocks/`。共享 JSON 在 `tests/fixtures/contracts/`，双格式合成样本在 `tests/fixtures/imports/`，浏览器用例在 `frontend/tests/e2e/`。 |
| 验收基线 | 范围独立的合成账号和来源，每种格式独立重置两个业务库及授权。领域用语沿用规格中的招聘发布、来源证据、导入批次、字段差异和核验依据。范围控制、字段投影和正式写入均由服务端裁决。 |

依据为 [业务范围与统一模板](./spec.md#范围边界)、[当前验收标准](./spec.md#当前里程碑人工导入)、[工程根目录与文件归属](./plan.md#工程根目录与文件归属)、[架构追踪编号](./plan.md#架构追踪编号)、[端到端里程碑](./plan.md#端到端里程碑)、[项目宪法](./.codex/rules/constitution.md) 和 [执行协议](./AGENTS.md)。

## 里程碑导航

| 切片 | 任务 | 可运行的出口 |
| --- | --- | --- |
| M1 | T001–T060 | 从同源入口登录，上传两种格式，经网关完成新增到出处查询；验证百行三错与越权拒绝。 |
| M2 | T061–T088 | 从预览查看重复与差异，保存核验依据，验证整批更新、跳过或退回。 |
| M3 | T089–T111 | 双会话及故障验收在 T109 汇合，T110 复跑十项双格式验收，T111 核对交付证据。 |

## 本地开发构建不变项

从项目根执行下列命令。工具版本和依赖约束以[计划第 6 节](./plan.md#版本适配与验证门槛)为准。

| 不变项 | 固定约束 | 验证与负责的任务 |
| --- | --- | --- |
| 后端工具链 | 宿主机使用实际 JDK 8 编译、测试和运行，发行版和更新号可不同。仓库 Wrapper 固定 Maven 3.9.16。 | T001 用 `./backend/mvnw -v` 核对 Maven 3.9.16 和 Java 1.8，再运行 `./backend/mvnw -f backend/pom.xml verify`。T004 用 JDK 8 的 `javap -verbose` 检查三个入口类均为 major version 52。 |
| 后端模块与依赖 | 父 POM 聚合网关、用户、数据三个服务，基础包分别为 `com.yt.gateway`、`com.yt.user`、`com.yt.data`。父 POM 管理 Boot 2.7.18 和 Cloud 2021.0.9，Gateway 解析为 3.1.9。需显式选定的依赖补丁经首次兼容性验证后写入 POM。 | T001 检查 Wrapper 配置，运行 `./backend/mvnw -f backend/pom.xml help:effective-pom` 和 `./backend/mvnw -f backend/pom.xml dependency:tree`。T004 核对入口类包名及源码路径。 |
| 前端工具链 | 宿主机使用 Node 24.x、pnpm 12.22.0。`frontend/package.json` 声明 `engines.node` 为 `24.x`、`packageManager` 为 `pnpm@12.22.0`。Vue 3、Vite 8 等依赖由提交的 `frontend/pnpm-lock.yaml` 固定。 | T002 核对 `node -v`、`pnpm --version`。从干净工作区执行 `pnpm --dir frontend install --frozen-lockfile`、`pnpm --dir frontend run typecheck`、`pnpm --dir frontend run build`，核对锁文件内容与安装前一致。 |
| 本地联调 | Compose 提供 MySQL 8.4/InnoDB、独立的 `user_db` 与 `data_db`、Nacos、Redis，以及端到端验收使用的 Nginx 同源入口。Vite 和 Nginx 都将 `/api` 转发至网关。 | T003 执行 `docker compose -f deploy/compose.yaml config --quiet`，启动基础设施后分别用两个业务账号连接数据库并核对权限。T060 经 Nginx 和 Vite 前端地址验证登录与批次请求。 |

## 执行与取证

- 依赖栏列直接前置，传递依赖一并生效。按编号执行即可得到拓扑顺序。`[P]` 标出起步时可并行且写入文件不重叠的任务。每项列主要产物，出口验证列执行或补充的用例文件。任务给出的类名、文件名和联调编排文件是本清单为执行选定的落点。
- **红灯 → 绿灯** 成对执行。用例名称或 JUnit 显示名直接引用 AC 编号和规格中的行为描述。先运行所列测试，保留输入、期望与实际差异。对已有行为保留通过的回归断言，对此次新增的行为观察红灯。可先提供最小可编译签名，让失败落在契约或行为断言上。依赖未启动、编译失败、缺少测试数据均不能充当行为红灯。绿灯任务复跑同组用例并回归被改模块的既有测试。
- JUnit 定向命令从项目根执行。需要联调时先启动基础设施和用例所依赖的服务，在专用测试库装载该场景的初始基线。持久化、锁和回滚使用真实 MySQL 8.4/InnoDB；Service 单测可用 Mockito 4 模拟 Mapper、Clock 或内部 HTTP。前后端契约共读同一份 JSON。
- 纯配置和样本准备以各任务的检查结果验收。集成验证与里程碑出口复验已交付行为。浏览器用例执行方式为 `pnpm --dir frontend exec playwright test tests/e2e/<文件名>`，从同源前端地址进入。出口出现失败时记录对应 AC 和复现条件，修复后复跑再勾选。
- 后续若修改公开路由或 DTO，在同一变更中同步 Controller、前端类型与 Service、JSON 样例，并通过 MVC 契约、前端类型检查和对应联调。B1–B5 的合成条件仅适用于开发验收。

## Phase 1 · M1 · 构建基线与验收输入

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

## Phase 5 · M2 · 核验交互与端到端验收

- [ ] T082 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [ARCH-06] [Phase 5] [Size: S] **红灯** 编写字段核验及退回结果转换的失败测试。共读 confirmations、review-result 样例；核对 PUT 完整替换、POST 仅 revision、两个警告码、行级问题、旧/新值精度。
  - 依赖：T081。主要文件：`frontend/src/services/review.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-21、AC-22、AC-26；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [ ] T083 [REQ-02] [AC-19] [AC-21] [AC-22] [AC-26] [ARCH-06] [Phase 5] [Size: M] **绿灯** 扩展批次 Service，接入核验提交及原结果复用，保留旧/拟值与可见依据。
  - 依赖：T082。主要文件：`frontend/src/services/imports.ts`、`frontend/src/api/types/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/services/review.test.ts`。完成判据：请求不含拟写入值、核验人及时间；返回原批次和新预览可区分。来源：`spec.md` AC-19、AC-21、AC-22、AC-26；`plan.md` §3 前后端联动验证约束、核心 DTO 与错误语义。

- [ ] T084 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-07] [Phase 5] [Size: S] **红灯** 编写批次核验状态切换的失败测试。模拟保存部分、补齐、撤回、旧页面 409、提交 422 和重新上传命中已生效文件。
  - 依赖：T083。主要文件：`frontend/src/stores/review.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- [ ] T085 [REQ-02] [AC-19] [AC-21] [AC-22] [ARCH-07] [Phase 5] [Size: M] **绿灯** 通过导入 Store 替换核验集合，采用服务端最新 revision 和状态，区分刷新当前批次和查看原结果。
  - 依赖：T084。主要文件：`frontend/src/stores/imports.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/stores/review.test.ts`。完成判据：失败不会将未保存依据标成已确认，过时页面可刷新；已生效文件展示原批次。来源：`spec.md` AC-19、AC-21、AC-22；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- [ ] T086 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-07] [Phase 5] [Size: S] **红灯** 编写逐字段核验交互的失败测试。覆盖只读原出处、旧/拟值、输入依据、部分保存/撤回、阻断问题与可继续的重复提示；同批冲突展示所有关联行。
  - 依赖：T085。主要文件：`frontend/src/components/FieldConfirmations.test.ts`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：命中本项预期断言并记录失败差异。来源：`spec.md` AC-20、AC-21、AC-22、AC-26；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- [ ] T087 [REQ-02] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-07] [Phase 5] [Size: M] **绿灯** 在批次详情接入差异分页、逐字段核验和整批提交反馈，展示获准的核验人、时间及依据。
  - 依赖：T086。主要文件：`frontend/src/components/FieldConfirmations.vue`、`frontend/src/pages/ImportBatchPage.vue`。
  - 验证：执行 `pnpm --dir frontend exec vitest run src/components/FieldConfirmations.test.ts`。完成判据：分析员可核对原始出处并完成核验，提交退回可定位行和字段，未知与空白旧值呈现正确。来源：`spec.md` AC-20、AC-21、AC-22、AC-26；`plan.md` §3 页面与状态、§5 当前验收逐项映射。

- [ ] T088 [REQ-02] [AC-19] [AC-20] [AC-21] [AC-22] [AC-26] [ARCH-10] [Phase 5] [Size: M] **出口** 执行 M2 浏览器验收，分别上传两格式的逐案样本，走通重提原文件、另一文件跳过、两类警告、核验更新和两种业务退回。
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

## Phase 7 · M3 · 浏览器回归与交付核对

- [ ] T109 [REQ-01] [REQ-02] [AC-19] [AC-23] [AC-24] [AC-25] [ARCH-10] [Phase 7] [Size: M] **出口** 执行双会话浏览器验收：两用户先后修改同一发布、预览后撤权、权限服务不可用、限流、成功响应丢失及隐私样本。
  - 依赖：T094、T096、T097、T102、T104、T108。主要文件：`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：通过 Nginx 运行 Playwright 的 import-failures.spec.ts，核对页面、请求 ID 和数据库状态；仅运行当前三服务及其基础设施；另分别断开 Redis、触发 429 及中断权限服务，检查页面恢复路径与限制。完成判据：用户能按错误码选择重传、刷新或稍后重试；未披露受限内容；丢失响应后重试取得原结果且只生效一次。来源：`spec.md` AC-19、AC-23、AC-24、AC-25；`plan.md` §3 前后端联动验证约束、§6 M3 并发、撤权与依赖故障验收。

- [ ] T110 [REQ-01] [REQ-02] [AC-02] [AC-18] [AC-19] [AC-20] [AC-21] [AC-22] [AC-23] [AC-24] [AC-25] [AC-26] [ARCH-10] [Phase 7] [Size: M] **回归** 执行人工导入完整回归，把每项 AC 的 Excel 和 UTF-8 CSV 结果并排核对；并发、故障和隐私断言保留服务端与数据库证据。
  - 依赖：T109。主要文件：`frontend/tests/e2e/manual-import.spec.ts`、`frontend/tests/e2e/review-import.spec.ts`、`frontend/tests/e2e/import-failures.spec.ts`。
  - 验证：在宿主机实际 JDK 8 执行 `./backend/mvnw -f backend/pom.xml verify`。按 T002 使用冻结锁文件安装，运行 `pnpm --dir frontend run typecheck`、`pnpm --dir frontend exec vitest run`、`pnpm --dir frontend run build` 和 `pnpm --dir frontend exec playwright test`，覆盖三组浏览器用例。每个 AC、每种格式重置相同两库基线、权限、限流状态及故障条件。完成判据：10 × 2 个验收单元均有通过记录；业务结果等价，独立生成的 ID、请求标识和时间按语义比对；AI 和课程服务停用时全链路通过。来源：`spec.md` AC-02、AC-18、AC-19、AC-20、AC-21、AC-22、AC-23、AC-24、AC-25、AC-26；`plan.md` §5 当前验收逐项映射、§6 M3 并发、撤权与依赖故障验收。

- [ ] T111 [ARCH-10] [Phase 7] [Size: S] **交付核对** 登记构建使用的实际 JDK、Wrapper 所用 Maven、Node、pnpm、Docker 引擎和 Compose 版本，以及 T110 各构建和测试命令的执行结果。汇总 M1–M3 的验证证据及 B1–B5 的上线限制，核对本清单勾选状态与实际结果。
  - 依赖：T110。主要文件：`tasks.md`。
  - 验证：逐项查阅失败/通过测试记录、两格式验收矩阵、运行环境版本和里程碑出口证据；核对本文后续事项。完成判据：每项已勾选任务均有对应证据；失败项保留未完成状态；合成验收结论与生产待决事项分别记录。来源：`plan.md` §1 Spec 审查、§5 当前验收逐项映射、§6 端到端里程碑。

## 验收追踪矩阵

下表列出每项 AC 的代表性红灯、相邻实现和验收出口。任务标签可检索到同一 AC 的其他层级及异常分支。M3 完整回归按格式分别登记结果。

| 规格 | 可核对的业务结果 | 代表性测试 → 实现 | 验收出口 |
| --- | --- | --- | --- |
| AC-02 | 格式等价、查询出处、人数及日期未知 | T022 → T023，T024 → T025，T032 → T033，T058 → T059 | T060、T110 |
| AC-18 | 100 行中定位三条错误，正式记录维持原样 | T026 → T027，T030 → T031，T034 → T035，T056 → T057 | T060、T110 |
| AC-19 | 同文件重提返回原结果，跨文件同发布跳过 | T066 → T067，T072 → T073，T080 → T081 | T088、T095、T109、T110 |
| AC-20 | 有出处无标识可导入，同名不同标识分别保留 | T062 → T063，T070 → T071，T086 → T087 | T088、T110 |
| AC-21 | 人数 3→5、空白学历保留、更新依据可查 | T066 → T067，T074 → T075，T076 → T077，T086 → T087 | T088、T110 |
| AC-22 | 新增与未核验更新同批退回并定位到字段 | T074 → T075，T076 → T077，T080 → T081 | T088、T110 |
| AC-23 | 快照过期整批退回，已生效的并发结果保留 | T089 → T090，T091 → T092，T093 → T094 | T109、T110 |
| AC-24 | 获准字段可核对，联系信息未持久留存或展示 | T020 → T021，T100 → T101，T105 → T106 | T102、T109、T110 |
| AC-25 | 越权拒绝、数据无披露、撤权或依赖失败阻止未准入提交 | T014 → T015，T018 → T019，T036 → T037 | T060、T097、T109、T110 |
| AC-26 | 同批相同标识且人数冲突，列出两行和字段并零生效 | T064 → T065，T070 → T071，T080 → T081 | T088、T110 |

## 后续／待确认

| 来源 | 本次合成验收口径与后续决策 |
| --- | --- |
| B1 · O-01/O-02 | 使用固定的合成来源、授权及字段投影。学校确认真实来源的取得、留存、展示、脱敏和证据规则，并以获准实际样本单独验收后，方可启用该来源。 |
| B2 · O-01/O-04 | 合成验收使用独立范围与预置账号，按锁内最终权限检查判定当前事务准入。生产身份、重叠范围内的发布归属、跨服务撤权与在途提交的先后仍待确认。 |
| B3 · O-02 | 合成模板采用计划规定的时间及标识匹配格式。旧空新有须核验、双标识指向不同既有发布须整批退回，已纳入 M2；真实文件格式和已有发布间合并另行评审。 |
| B4 · O-05 | 合成环境使用有界同步解析和数据变化判定过期。生产容量、吞吐、可用性、额外预览时限、留存清理与幂等记录衔接、审计事件及期限待量化。 |
| B5 | 用实际 JDK 8 验证合成构建及运行。投产前确认 JDK 发行版、Spring 支持和补丁来源，再验证实际投产依赖。 |
| 后续业务 | 定期接入、统计与趋势、AI 抽取与复核、课程维护与审批、完整账户管理和审计按后续 AC-01、AC-03 至 AC-17 另行排期。RocketMQ、XXL-Job、对象存储随相应需求接入。 |

依据为 [规格中的风险与待确认项](./spec.md#风险假设与待确认项)、[计划的缺口与解除条件](./plan.md#spec-审查) 和 [后续验收追踪](./plan.md#后续验收追踪)。

## 独立原型补充任务

- [x] P-AI-01 管理员编辑、切换演示模型，验证新结果采用当前模型、历史结果保留原配置。
- [x] P-AI-02 五角色按授权对象发起分析并回查结果，通过真实浏览器直接打开 HTML 验证角色隔离和会话恢复。
