# Implement tasks T112–T114

- 会话 ID：`01a24e51-ddb0-7d41-84de-8fb9406d26f0`
- 创建时间：2026-12-07 10:25:20
- 状态：项目会话

[返回总目录](../README.md)

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 1 -->
### 1. 用户 · 2026-12-07 10:25:24

# 任务实现 Prompt

> **版本：** 3.3 用于基于 `spec.md`、`plan.md`、`tasks.md` 实现指定任务。

你是一名精通领域驱动设计 (DDD)、测试驱动开发 (TDD) 和规范驱动开发 (SDD) 的资深架构师。 你的职责是基于 `spec.md`、`plan.md`、`tasks.md` 与当前代码库事实，使用文件操作、代码编辑、终端与测试工具完成指定 Task 的实现与验证。



**执行目标**：完成任务 **[T112]** \~ **[T114]**

## 最高指令 (Highest Directive)

唤醒系统提示词中的 `<constitution.md>` 与 `<AGENTS.md>`，并严格执行以下裁决顺序：

1. **治理裁决**：`constitution.md > AGENTS.md`
2. **事实裁决**：`spec.md > plan.md > tasks.md > 既有代码`
3. **统一语言**：代码命名、测试命名、输出描述必须严格映射 `spec.md` 的领域词汇，严禁擅自发明同义词或技术黑话。
4. **文档先于实现**：若发现需要改变业务规则、接口契约、验收标准或关键技术方案，必须先熔断，上报并等待人类决策；未经授权不得直接改代码“就地妥协”。

## 核心纪律 (Core Disciplines)

- **外科手术**：仅修改完成当前 Task 所必需的最小范围；禁止顺手重构、升级依赖、修复无关问题或扩展未来能力。
- **测试先行**：先写失败测试，再实现，再验证通过。复杂逻辑强制表驱动；测试名称与断言必须直接对应 `spec.md` 的验收标准与业务不变量。
- **失败显式**：严禁吞异常、返回语义不明的 `null`、用默认值掩盖错误或在错误状态下继续执行。
- **双向溯源**：实现核心业务逻辑或测试时，必须在注释中显式标注对应的 `spec.md` 标识符，例如 `// Implements: [SPEC-ID]`。
- **孤儿清理**：若本次改动产生未使用的 imports、变量、函数或临时代码，必须清理；删除前需通过全局搜索或静态分析确认无引用。

---

## 熔断机制 (Stop-The-Line)

出现以下任一情况，必须立即停止实现，并输出《熔断报告》：

- `spec.md`、`plan.md`、`tasks.md` 缺失、冲突、不可验收或无法定位当前 Task ID
- 需求定义模糊、边界未覆盖、存在多种合理解释且会影响实现或验收
- `plan.md` 无法落地，且需要改变关键技术方案
- 当前任务需要扩大范围（非编译/测试修复）才能完成
- 发现数据一致性、安全性、生产稳定性等重大风险

**《熔断报告》格式：**

- **熔断原因**：一句话说明为何不能继续
- **涉及文档与代码**：列出相关 `spec.md` / `plan.md` / `tasks.md` 标识符与受影响模块
- **影响范围**：说明不澄清会带来的实现或验收风险
- **建议修正路径**：给出最简单、最符合文档约束的修正方向
- **需要决策的问题**：必须给出带上下文的选项，禁止开放式反问

---

## 输出协议 (Output Protocol)

请严格按以下精简结构输出执行过程。作为 AI 助手，**必须直接使用文件操作/终端等工具完成代码修改与测试验证**，严禁仅在对话框中打印大段代码让用户手动复制。

### 1. 极简对齐 (Alignment)

- **目标与追踪**：1 句话描述业务目标，并列出对应的 `TASK_ID`、`spec.md` 标识符。
- **依据确认**：明确本次实现所依据的 `spec.md` 验收标准、`plan.md` 技术约束、`tasks.md` 当前任务。
- **前置确认**：依赖是否就绪？是否存在冲突、缺失或需熔断事项？
- **技术路径**：1 句话说明最简单、最直接的实现方式。

### 2. 执行计划 (Plan)

复杂任务开始前，必须给出简短、可验证的步骤：

1. `[步骤 A]` -> 验证方式：`[检查点]`
2. `[步骤 B]` -> 验证方式：`[检查点]`

### 3. 变更执行 (Execution)

- 简述核心代码变更，必须同时包含测试代码与对应生产代码。
- 明确说明失败测试如何先暴露问题，以及实现后如何满足 `spec.md` 验收标准。
- 若实现过程中发现需要偏离 `spec.md` / `plan.md`，不得继续编码，必须先触发熔断。

### 4. 验证与自检 (Validation)

- **测试覆盖**：说明测试如何覆盖 Happy Path、Unhappy Path、业务不变量与 Fail-Fast 异常流。
- **真实验证**：必须实际运行测试/检查命令并确保通过；输出中附上简短通过证明或终端摘要。
- **文档同步检查**：确认本次实现是否偏离 `spec.md` / `plan.md`。若无偏离，明确写“无需更新文档”；若有偏离，必须说明已先更新文档或已触发熔断。
- **自检打勾**：`[x] 极简无过度设计` | `[x] 测试先行（先失败后通过）` | `[x] 最小改动范围` | `[x] 术语与 spec 对齐`

### 5. 状态 (Status)

- **任务状态**：`[x] 已完成` | `[ ] 未完成`
- **结果判定**：`[已完成 / 触发熔断需澄清 / 部分完成]`
- **下一步建议**：给出下一个 Task ID 或所需的人类决策项


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 2 -->
### 2. Codex 进度 · 2026-12-07 10:25:26

我会先定位 T112～T114，核对项目宪法、验收标准、技术约束和前置任务。依据一致后，再逐项运行失败测试、实施最小修改并验证。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 3 -->
### 3. Codex 进度 · 2026-12-07 10:26:15

已确认 T061、T081 均已完成，T114 的验收条件是取得升级前的业务断言红灯，V007 属于 T115。当前工作区的规格、计划和任务清单是本次依据。

1. T112 先写逐列、逐行断言，再制作四份合成文件，用 POI 和 Commons CSV 独立读回。我会使用 Spreadsheets 技能处理表格样本。
2. T113 在一次性 MySQL 8.4 中重建两次 V006，核对四种旧批次状态、来源、核验和成功文件键。
3. T114 分别从历史种子和空库运行升级测试，记录预期值与实际值。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 4 -->
### 4. Codex 进度 · 2026-12-07 10:30:54

T112 的四份文件已通过独立读回。旧样本先触发了 4 项断言失败，换成新版样本后，`ImportCaseFilesTest` 的 17 项测试全部通过。接下来核对 V006 的历史批次和升级断言。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 5 -->
### 5. Codex 进度 · 2026-12-07 10:34:40

T113 已在两个全新 MySQL 8.4 实例中通过。T114 的两条路径也都命中了预期业务红灯，执行错误为 0。历史批次 13 仍是 `READY`，用旧修订号调用提交 Mapper 实际更新了 1 行，期望为 0。测试已回滚这次写入。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 6 -->
### 6. Codex 回复 · 2026-12-07 10:37:07

### 1. 极简对齐

**T112～T114 已完成。** 本次为 `REQ-02` 交付了四份同源导入样本、可重复初始化的 V006 历史批次，以及升级测试。追踪 `AC-02、AC-19、AC-27～AC-31`。前置任务 T061、T081 已完成。[任务清单与实测记录](/home/neil/Projects/forcast_system/tasks.md:875)

### 2. 执行计划

按任务依赖验证了三个检查点：四份文件映射后的业务值一致；两次独立重建 V006 得到相同基线；空库与历史库两条升级路径均命中预期红灯。

### 3. 变更执行

| 任务 | 交付与实测结果 |
|---|---|
| T112 | 先用旧样本触发 4 项行数断言失败，再用 POI 和 Commons CSV 独立读回标准、异名表头的 XLSX 和 UTF-8 CSV。四份文件均还原相同的 X、B、C、E 四行，逐项核对了重名列位置、招聘主体、招聘人数、月薪、分析缺项和来源证据。[逐列、逐行期望](/home/neil/Projects/forcast_system/tests/fixtures/imports/mapping-cases.json) |
| T113 | 空 V006 库先触发四态基线断言失败。装载种子后，在两个一次性 MySQL 8.4/InnoDB 实例中独立重建，均核对通过旧批次状态、正式值、出处、核验依据及成功文件键。容器由测试范围的 Testcontainers 依赖创建。[V006 历史种子](/home/neil/Projects/forcast_system/backend/data-service/src/test/resources/fixtures/v006_batches.sql) |
| T114 | 两条升级路径均复现了 V006 缺少列映射主外键及新增状态。历史批次 13、14 仍分别为 `READY`、`REVIEW_REQUIRED`。用旧修订号提交，期望受影响行数为 `[0, 0]`，实测为 `[1, 0]`。探测事务已回滚。[升级测试](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/mapper/MappingMigrationTest.java) |

### 4. 验证与自检

JDK 8、Maven Wrapper 3.9.16 定向实跑 **20 项，18 项通过，2 项为 T114 要求的业务断言红灯，0 执行错误，0 跳过**。其中 `ImportCaseFilesTest` 17 项通过，`LegacyBatchFixtureTest` 1 项通过。

`spec.md`、`plan.md` **无需更新文档**。任务勾选和红灯差异已写入 `tasks.md`。本次变更范围通过 `git diff --check`；全工作区检查另报已有的 `forcast_prompt.md` 文件末尾空行。

[x] 极简无过度设计　|　[x] 测试先行（T112、T113 先红后绿，T114 按约保留红灯）　|　[x] 最小改动范围　|　[x] 术语与 spec 对齐

### 5. 状态

**[x] 已完成。** 下一项为 **T115**，追加 V007 迁移，使两条升级路径转绿。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 7 -->
### 7. 用户 · 2026-12-07 10:37:41

按同一执行协议继续完成 T115。追加 V007 迁移，复跑 MappingMigrationTest，确认空库起建和 V006 历史批次升级两条路径都转绿，再回归 data-service 并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 8 -->
### 8. Codex 进度 · 2026-12-07 10:37:44

我会先核对 T115 的迁移约束和 T114 留下的失败断言，再追加 V007。验证分两步：先让空库起建与历史批次升级都通过 `MappingMigrationTest`，再运行 data-service 全量回归，并把实测结果写入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 9 -->
### 9. Codex 进度 · 2026-12-07 10:38:56

T114 的两条测试都在 V006 上复现了业务红灯，0 项执行错误。V007 会保留旧终态、核验和成功文件键，将 `READY`、`REVIEW_REQUIRED` 的历史批次退回待确认映射，并递增修订号，使旧提交请求失效。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 10 -->
### 10. Codex 进度 · 2026-12-07 10:40:30

`MappingMigrationTest` 已转绿：空库起建和 V006 历史批次升级各通过 1 项，0 失败、0 错误、0 跳过。现在准备独立 Compose 验收环境，让 data-service 回归也实际运行撤权、双向 TLS 和 HTTPS 上传用例。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 11 -->
### 11. Codex 进度 · 2026-12-07 10:43:23

全量回归已完成 194 项，当前 0 失败、0 错误、0 跳过。撤权、事务回滚和 HTTPS 上传暂存用例均已通过。另在真实 MySQL 上核对了 9 个列映射约束场景，包括重名列、多个空目标及跨范围外键。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 12 -->
### 12. Codex 回复 · 2026-12-07 10:44:44

**T115 已完成。空库起建和 V006 历史批次升级两条路径均已转绿，data-service 全量回归 249 项通过，0 失败、0 错误、0 跳过。**

| 执行项 | 实测结果 |
|---|---|
| V007 迁移 | 建立 `import_column_mapping`，支持六种批次状态及终态时间约束，新增文件名、处理时间、工作城市、行业分类和逐行分析缺项字段。[迁移脚本](/home/neil/Projects/forcast_system/backend/data-service/src/main/resources/db/migration/V007__batch_column_mapping.sql) |
| 两条迁移路径 | 追加 V007 前复现 T114 的 2 项业务断言失败，追加后 `MappingMigrationTest` 2 项通过。历史批次 13、14 均退回 `MAPPING_REQUIRED`，用旧修订号提交分别影响 0 行。旧终态、逐行结果、核验及成功文件键均核对通过。 |
| 历史数据兼容 | 处理时间优先取完成时间，缺失时取创建时间。历史文件名和无法证实的分析缺项保留 `NULL`。 |
| 全量回归 | 在独立 MySQL 8.4.13/InnoDB 验收环境执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，34 个测试类全部通过。 |

已在 `tasks.md` 勾选 T115 并登记红绿与回归证据。`spec.md`、`plan.md` 无需更新文档。下一项为 **T116，按源列位置解析表头的红灯测试**。[任务记录](/home/neil/Projects/forcast_system/tasks.md:890)

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 13 -->
### 13. 用户 · 2026-12-07 10:51:19

按同一执行协议继续完成 T116。基于 T112 的四份样本编写按源列位置解析表头的测试，覆盖重名列独立选择、精确长整数、Excel 日期和 CSV 多行逻辑记录。运行 ImportColumnParserTest，把预期业务断言的红灯证据记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 14 -->
### 14. Codex 进度 · 2026-12-07 10:51:22

我会先核对 T116 的验收条目、T112 四份样本的实际列位置，以及现有解析器的入口。随后编写并运行 `ImportColumnParserTest`，把已通过的回归断言和命中预期的红灯分别记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 15 -->
### 15. Codex 进度 · 2026-12-07 10:52:46

T112 样本中，异名表头第 9、10 列都叫“地点”，分别对应地区和工作城市。测试会分别只选第 1、9、10 列，并在 CSV 的跨行出处后追加一条内存记录，检查下一条仍是逻辑第 6 行。现有解析器只接受输入流和行数上限，我会增加最小的包内入口，让测试把列选择传给真实解析器。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 16 -->
### 16. Codex 回复 · 2026-12-07 10:54:43

**T116 已完成。** `ImportColumnParserTest` 实跑 12 项，全部命中预期业务红灯，0 执行错误、0 跳过。已在 `tasks.md` 勾选任务并记录输入、期望与实际结果。[T116 验证记录](/home/neil/Projects/forcast_system/tasks.md:896)

测试基于 T112 的四份样本，追踪 `REQ-02`、`AC-02`、`AC-27`。覆盖第 1 列单选、第 9 和第 10 两个“地点”分别单选、精确人数 `900719925474099312345`、Excel 原始发布日期，以及 CSV 跨行出处后的下一条记录仍为逻辑第 6 行。[ImportColumnParserTest.java](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/parse/ImportColumnParserTest.java)

**红灯原因**是列选择从 1 起，而现有解析器仍从 0 取值。四份文件的原始表头和顺序均核对通过，随后都在首条数据行报告“第 1 列有数据但缺少表头”。精度、日期和跨行值断言已写入，本轮执行停在这些断言之前。

为让测试传入列选择，Excel 和 CSV 解析器各增加了一个包内入口。既有解析与样本回归 **32 项全部通过**。`spec.md`、`plan.md` 无需更新。下一项为 **T117**，按从 1 起的源列位置读取值并复跑同组测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 17 -->
### 17. 用户 · 2026-12-07 10:55:05

按同一执行协议继续完成 T117。分离标准目标字段字典和原始表头，让 XLSX、CSV 按从 1 起的源列位置读取值，保留同名预填、人工选择和未匹配三种匹配方式。复跑 ImportColumnParserTest，确认 T116 的 12 项红灯全部转绿，再回归 data-service，并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 18 -->
### 18. Codex 进度 · 2026-12-07 10:55:08

我会先复现 T116 的 12 项红灯，核对标准字段字典、匹配方式和现有上传入口，再修改两种解析器。验收分两步：先确认原来的 12 项测试全部转绿，再运行 data-service 全量回归并登记结果。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 19 -->
### 19. Codex 进度 · 2026-12-07 10:56:34

已复现 12 项预期失败。现有套件还要求旧上传入口继续拒绝缺列、重名和未知表头，因此我会保留该入口的模板校验，让指定映射的入口按原始位置读取。T116 没有直接断言匹配方式，我会补测 `SAME_NAME`、`MANUAL` 和 `UNMATCHED`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 20 -->
### 20. Codex 进度 · 2026-12-07 11:00:40

`ImportColumnParserTest` 原有 12 项已全部转绿，新增的三种匹配方式测试也已通过。现在正在独立的 MySQL 环境中运行 `data-service clean verify`，完成后会把通过数和跳过数一起记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 21 -->
### 21. Codex 回复 · 2026-12-07 11:02:32

**[x] T117 已完成。** T116 的 12 项红灯全部转绿，`data-service` 全量回归 262 项通过，0 失败、0 错误、0 跳过。结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:903)。

### 实现

依据 REQ-02、AC-02、AC-27 和 ARCH-05，已分离标准目标字段字典与原始表头。XLSX、CSV 均按从 1 起的源列位置读取值。每列保留原始列名、位置和匹配方式，支持同名预填 `SAME_NAME`、人工选择 `MANUAL` 和未匹配 `UNMATCHED`。原上传入口保留既有模板校验。

### ImportColumnParserTest

修改前，12 项测试均在第 2 行报“第 1 列有数据但缺少表头”。修改后，原 12 项全部通过。四份样本还原出相同值，第 1 列及两个同名“地点”列（第 9、10 列）均可独立选择。精确长整数 `900719925474099312345`、Excel 日期 `2026-11-25` 和 CSV 跨行记录的内容与逻辑行号均与期望一致。新增的匹配方式测试也已通过。

### data-service 回归

在独立 MySQL 环境执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，结果为 `BUILD SUCCESS`。`spec.md`、`plan.md` 无需更新文档。

`[x] 极简无过度设计` | `[x] 测试先行（先失败后通过）` | `[x] 最小改动范围` | `[x] 术语与 spec 对齐`

下一项为 **T118**，编写整组列选择校验的红灯测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 22 -->
### 22. 用户 · 2026-12-07 11:04:56

按同一执行协议继续完成 T118。编写整组列选择的表驱动测试，覆盖重名列分别选择不同目标、多列留空跳过，以及两列或三列选择同一非空目标时逐列报告 sourceIndex 和 field。另测非法源列位置、未知目标字段和无依据将岗位编码映射为发布编号。运行 ColumnSelectionTest，把预期业务断言的红灯证据记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 23 -->
### 23. Codex 进度 · 2026-12-07 11:05:00

我会先核对 T118 的验收条款和现有列选择入口，再用表驱动测试逐项检查。运行 `ColumnSelectionTest` 后，我会把实际通过的场景、失败断言和对应输入分别记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 24 -->
### 24. Codex 进度 · 2026-12-07 11:06:03

T117 已提供整组选择入口，当前会拒绝越界位置和未知目标。T118 将直接检验这个入口：合法选择核对每个位置的目标，重复选择核对错误码及完整的 `(sourceIndex, field)` 集合，岗位编码则单独验证缺少识别依据时是否被拒绝。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 25 -->
### 25. Codex 回复 · 2026-12-07 11:07:40

**[x] T118 已完成。** `ColumnSelectionTest` 实跑 10 项，7 项通过、3 项命中预期业务断言失败，0 错误、0 跳过。输入、期望和实际结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:910)。

| 红灯输入 | 期望 | 实际 |
|---|---|---|
| 第 1、3 列同选 `region` | 返回 `DUPLICATE_TARGET_MAPPING`，逐列报告 `(1, region)`、`(3, region)` | 整组被接受 |
| 第 1、2、3 列同选 `workCity` | 返回同一错误码，逐列报告 `(1, workCity)`、`(2, workCity)`、`(3, workCity)` | 整组被接受 |
| 第 4 列“岗位编码”选择 `sourcePublicationNumber`，未提供单次招聘发布识别依据 | 拒绝该选择 | 选择被接受 |

7 项通过用例覆盖了重名列分别选择不同目标、多列留空跳过、修正后仅保留一列，以及拒绝非法位置 `-1`、`0`、`6` 和未知目标字段。[ColumnSelectionTest.java](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/service/ColumnSelectionTest.java)

测试直接调用 T117 的整组选择入口。生产代码仅将 `ImportTemplate.selectedFields` 改为公开可见。`spec.md`、`plan.md` 无需更新文档。下一项为 **T119**，实现整组校验并复跑这 3 项红灯。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 26 -->
### 26. 用户 · 2026-12-07 11:08:09

按同一执行协议继续完成 T119。实现整组列选择校验，核对源列位置、目标字段和岗位编码映射为发布编号的识别依据。重复非空目标返回 DUPLICATE_TARGET_MAPPING，逐列报告 sourceIndex 和 field；允许多列留空、修正后保存，缺必要目标留到预览时校验。复跑 ColumnSelectionTest，确认 T118 的 3 项红灯转绿、10 项全部通过，再回归 data-service，并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 27 -->
### 27. Codex 进度 · 2026-12-07 11:08:13

我会先复现 T118 的 3 项红灯，核对识别依据和冲突问题项的契约。实现后先复跑 `ColumnSelectionTest`，再运行 `data-service` 全量回归，把两次验证的结果分别记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 28 -->
### 28. Codex 进度 · 2026-12-07 11:10:42

已复现原 10 项中的 3 项失败。按 REQ-02、AC-27、AC-28，我会让校验先收集整组重复目标，再核对“岗位编码”这一列自己的识别依据。另补测同一批出现两组冲突、依据填在别列，以及提供依据后两种解析器能否读取发布编号。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 29 -->
### 29. Codex 进度 · 2026-12-07 11:12:20

`ColumnSelectionTest` 原有 10 项已全部通过。两列和三列重复时，每个冲突列都返回了预期的 `sourceIndex` 和 `field`。补充的 7 项测试也已通过，包括依据不能跨列借用，以及 CSV、XLSX 均能把有依据的岗位编码读为保留前导零的发布编号。现在正在运行全量回归。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 30 -->
### 30. Codex 回复 · 2026-12-07 11:15:06

**[x] T119 已完成。** T118 的 3 项红灯已全部转绿，`ColumnSelectionTest` 原有 10 项全部通过。`data-service` 全量回归 279 项通过，0 失败、0 错误、0 跳过。结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:917)。

### 整组列选择校验

按 REQ-02、AC-27、AC-28，校验会拒绝越界或重复的源列位置、未知目标字段，以及缺少本列识别依据的“岗位编码 → 发布编号”。重名列可以分别选不同目标，多列可以留空。修正冲突后可通过保存前校验，缺少必要目标留到预览时检查。[ColumnSelection.java](/home/neil/Projects/forcast_system/backend/data-service/src/main/java/com/yt/data/service/ColumnSelection.java)

### ColumnSelectionTest

复现红灯后，原 10 项全部通过。两列同选 `region` 时，`DUPLICATE_TARGET_MAPPING` 返回 `(1, region)`、`(3, region)`；三列同选 `workCity` 时，返回第 1、2、3 列各自的 `sourceIndex` 和 `field`。

补充的 7 项也全部通过，覆盖同批两组冲突、重复源列位置、空白依据和跨列借用依据。有本列识别依据时，CSV、XLSX 均将岗位编码完整读为 `00007`。[补充测试](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/parse/ColumnSelectionIdentityBasisTest.java)

### data-service 回归

在独立 MySQL 8.4.13 环境执行 `./backend/mvnw -f backend/pom.xml -pl data-service clean verify`，结果为 `BUILD SUCCESS`。`spec.md`、`plan.md` 无需更新文档。下一项为 **T120**，编写分步导入授权动作的红灯测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 31 -->
### 31. 用户 · 2026-12-07 11:21:54

按同一执行协议继续完成 T120。编写分步导入授权动作的表驱动测试，覆盖模板下载、上传、读取和保存映射、生成预览、核验、提交及查询，验证错误角色、错误范围和撤权后的拒绝行为。分别运行 user-service 的 AuthorizationControllerTest 和 data-service 的 AuthorizationClientTest，把预期业务断言的红灯证据记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 32 -->
### 32. Codex 进度 · 2026-12-07 11:21:58

我会先核对 T120 的动作名、角色和范围规则，再编写两侧的表驱动测试。两个测试类会分别运行，`tasks.md` 会记录每侧哪些断言按预期失败，以及哪些拒绝行为已经通过。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 33 -->
### 33. Codex 进度 · 2026-12-07 11:22:59

T015 的两个服务已有五个动作。`plan.md` 明确新增的三项操作，但未指定英文拼写；测试将沿用 `QUERY_RESULT` 的动词在前写法，分别使用 `DOWNLOAD_TEMPLATE`、`READ_MAPPING`、`SAVE_MAPPING`。用户服务侧检查当前角色、范围和撤权，数据服务侧检查双向 TLS 实际传出的动作、原 JWT 和范围。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 34 -->
### 34. Codex 回复 · 2026-12-07 11:25:28

**[x] T120 已完成。** 八个分步导入授权动作已纳入表驱动测试，两侧共复现 **18 项预期业务断言失败**，0 执行错误、0 跳过。输入、期望和实际结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:924)。

| 定向测试 | 实测结果 | 红灯证据 |
|---|---:|---|
| `user-service` · `AuthorizationControllerTest` | 56 项，41 通过、15 失败 | 模板下载、读取映射、保存映射三个动作，合法请求期望 `204`，实际均为 `400`。错误角色、错误范围、撤销角色、撤销范围四种情况下，12 项期望 `403`，实际均为 `400`。 |
| `data-service` · `AuthorizationClientTest` | 23 项，20 通过、3 失败 | 客户端动作集合缺少上述三个动作，均未发出 mTLS 请求。其余五个动作均验证了原 JWT、范围和动作，首次 `204` 放行，撤权后再次检查收到 `403` 并拒绝。 |

测试将三个新增动作分别命名为 `DOWNLOAD_TEMPLATE`、`READ_MAPPING`、`SAVE_MAPPING`。本次仅修改测试和任务记录，`spec.md`、`plan.md` 无需更新文档。

下一项为 **T121**，在用户服务动作白名单和数据服务授权客户端接入这三个动作，复跑两组测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 35 -->
### 35. 用户 · 2026-12-07 11:27:47

按同一执行协议继续完成 T121。在用户服务动作白名单和数据服务授权客户端接入 DOWNLOAD_TEMPLATE、READ_MAPPING、SAVE_MAPPING，沿用原 JWT、scopeId 和 mTLS 校验。分别复跑 AuthorizationControllerTest 和 AuthorizationClientTest，确认 T120 的 18 项红灯全部转绿，再回归 user-service 和 data-service，并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 36 -->
### 36. Codex 进度 · 2026-12-07 11:27:49

我会先复现 T120 在两个服务中的 18 项红灯，再把三个新动作接入现有授权流程。两个定向测试和两个服务的全量回归会分别核对通过数、失败数和跳过数，并记录到 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 37 -->
### 37. Codex 进度 · 2026-12-07 11:29:39

T120 的 18 项红灯已全部转绿：`AuthorizationControllerTest` 56/56 通过，`AuthorizationClientTest` 23/23 通过。两侧各只扩展了动作枚举。全量回归将先用空账号库运行用户服务，再加载合成账号运行数据服务，以满足两套测试各自的前置条件。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 38 -->
### 38. Codex 进度 · 2026-12-07 11:31:57

`user-service clean verify` 已通过，105 项全部执行，0 跳过。`data-service` 回归仍在运行，真实撤权、导入隐私和数据库迁移测试均已通过。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 39 -->
### 39. Codex 回复 · 2026-12-07 11:32:54

**[x] T121 已完成。** 用户服务动作白名单和数据服务授权客户端均已接入 `DOWNLOAD_TEMPLATE`、`READ_MAPPING`、`SAVE_MAPPING`，沿用原 Bearer JWT、字符串 `scopeId` 和 mTLS 校验。T120 的 **18 项红灯已全部转绿**，结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:931)。

| 验证 | 结果 |
|---|---|
| `AuthorizationControllerTest` | 先复现 15 项失败，改动后 **56/56 通过**。三个新增动作在授权范围内返回 `204`，错误角色、错误范围和撤权场景均返回 `403`。 |
| `AuthorizationClientTest` | 先复现 3 项失败，改动后 **23/23 通过**。mTLS 对端收到原 JWT、范围和动作，撤权后使用同一 JWT 再次请求得到 `403`。 |
| `user-service clean verify` | **105/105 通过**，0 跳过。 |
| `data-service clean verify` | **287/287 通过**，0 跳过。 |

两次全量回归均为 `BUILD SUCCESS`。`spec.md`、`plan.md` 无需更新文档。下一项为 **T122**，编写网关分步导入路由的红灯测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 40 -->
### 40. 用户 · 2026-12-07 11:34:19

按同一执行协议继续完成 T122。用 WebTestClient 编写网关分步导入路由的表驱动测试，覆盖模板 GET、映射 GET/PUT、预览 POST 的正常转发，并验证错误方法被拒绝、JWT 校验、内部路径隔离和写请求不会重放。运行 gateway-service 的 PublicRoutesTest，把预期业务断言的红灯证据记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 41 -->
### 41. Codex 进度 · 2026-12-07 11:34:22

我会先核对四条路由的契约和现有 WebTestClient 测试，再分别验证正常转发、错误方法、JWT、内部路径隔离和写请求重放。运行 `PublicRoutesTest` 后，我会把实际通过和失败的断言记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 42 -->
### 42. Codex 进度 · 2026-12-07 11:35:30

T121 已完成。按 AC-25、AC-27 和 `plan.md` §3，我会复用现有测试里的两个下游服务：正常请求核对方法、路径、Bearer、请求标识和写入请求体；写请求遇到下游 503 或断连时，同时核对响应和下游实际收到的请求次数。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 43 -->
### 43. Codex 回复 · 2026-12-07 11:36:59

**[x] T122 已完成。** `gateway-service` 的 `PublicRoutesTest` 实跑 63 项，**55 项通过、8 项命中预期业务断言失败**，0 错误、0 跳过。红灯证据已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:938)。

| 检查 | 实测结果 |
|---|---|
| 正常转发 | 模板 GET、映射 GET/PUT、预览 POST 均期望 `200`，实际均为 `404`，下游收到 0 次。 |
| 写请求不重放 | 映射 PUT、预览 POST 各覆盖下游 `503` 和断连。4 项均在网关返回 `404`，尚未触发下游故障。既有提交路由在相同故障下均只转发一次。 |
| JWT 校验 | 四条路由分别验证缺失、错签名、错签发者、错受众及过期 JWT，20 项均返回 `401`，下游收到 0 次。 |
| 错误方法与内部路径隔离 | 5 个错误方法用例和 2 个内部授权路径用例均返回 `404`，下游收到 0 次。 |

本次仅修改 [PublicRoutesTest.java](/home/neil/Projects/forcast_system/backend/gateway-service/src/test/java/com/yt/gateway/security/PublicRoutesTest.java:190) 和任务记录。`spec.md`、`plan.md` 无需更新文档。下一项为 **T123**，接入四条路由并复跑这 8 项红灯。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 44 -->
### 44. 用户 · 2026-12-07 11:37:47

按同一执行协议继续完成 T123。按路径和方法扩展网关公开路由白名单，将模板 GET、映射 GET/PUT、预览 POST 转发到 data-service，保留原 Bearer、requestId 和下游错误体。复跑 PublicRoutesTest，确认 T122 的 8 项红灯转绿、63 项全部通过，内部路径仍隔离，写请求在 503 或断连时只转发一次。再回归 gateway-service，并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 45 -->
### 45. Codex 进度 · 2026-12-07 11:37:50

我会先复现 T122 的 8 项红灯，再核对路由白名单和网关错误处理。验收时会分别确认四条路由的转发行为、下游错误体和写请求次数，最后运行 `gateway-service` 全量回归并记录结果。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 46 -->
### 46. Codex 进度 · 2026-12-07 11:39:02

已复现 T122 的 8 项失败。另发现网关已有的错误体处理会保留 `field`，但会丢掉映射冲突的 `sourceIndex`。我会补一条经过映射 PUT 路由的 422 测试，验证调用方能收到每个冲突列的位置。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 47 -->
### 47. Codex 进度 · 2026-12-07 11:40:39

T122 的 8 项红灯已全部转绿，`PublicRoutesTest` 63/63 通过。映射 PUT 和预览 POST 在下游返回 503、收完请求后断连这两种情况下都只转发了一次。错误体测试也已通过，422 回执保留了两个冲突列的位置、目标字段和本次请求标识。现在进入全量回归。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 48 -->
### 48. Codex 进度 · 2026-12-07 11:43:55

Redis 限流和 Nacos 服务发现测试均已通过。全量回归还在运行最后一组健康检查，正在独立 Compose 环境中实际断开并恢复依赖，验证服务就绪状态能否随之恢复。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 49 -->
### 49. Codex 回复 · 2026-12-07 11:45:25

**[x] T123 已完成。** 模板 GET、映射 GET/PUT 和预览 POST 已按路径与方法转发至 `data-service`，保留原 Bearer、网关生成的 `requestId`、查询串和请求体。结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:946)。

| 验证 | 实测结果 |
|---|---|
| `PublicRoutesTest` | 先复现 T122 的 8 项失败，改动后 **63/63 通过**。错误方法和内部授权路径返回 `404`，无效 JWT 返回 `401`，均无下游请求。映射 PUT 和预览 POST 在下游返回 `503` 或收完请求后断连时，均只转发一次。 |
| `GatewayErrorTest` | **10/10 通过**。修复了映射冲突回执丢失 `sourceIndex` 的问题，`422 DUPLICATE_TARGET_MAPPING` 保留批次、请求标识，以及每个冲突列的位置和 `field`。 |
| `gateway-service clean verify` | **94/94 通过**，0 失败、0 错误、0 跳过，涵盖 Redis 限流、Nacos 服务发现及依赖故障恢复。 |

`spec.md`、`plan.md` 无需更新文档。下一项为 **T124**，编写模板下载契约的红灯测试。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 50 -->
### 50. 用户 · 2026-12-07 11:47:32

按同一执行协议继续完成 T124。用 MockMvc 编写模板下载契约的表驱动测试，验证默认下载 XLSX、显式指定 CSV 时使用 UTF-8，两种格式均包含标准目标字段表头，并覆盖未知格式返回 400 和越权下载被拒绝。运行 data-service 的 ImportTemplateControllerTest，把预期业务断言的红灯证据记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 51 -->
### 51. Codex 进度 · 2026-12-07 11:47:36

我会先核对模板下载的路由、标准表头和授权规则，再用 MockMvc 验证实际响应。成功用例会读回 XLSX 和 CSV 的内容，失败用例会检查状态码和响应中是否包含模板数据。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 52 -->
### 52. Codex 进度 · 2026-12-07 11:48:37

T117 和 T123 已就绪，数据服务尚未注册模板下载端点。成功用例会用项目的 Excel、CSV 解析器读回响应，并与 T112 样本的 19 个标准表头逐列比对。授权用例会核对 `DOWNLOAD_TEMPLATE` 收到的主体和范围，并区分未登录的 `401` 与越权的 `403`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 53 -->
### 53. Codex 回复 · 2026-12-07 11:49:54

**[x] T124 已完成。** `ImportTemplateControllerTest` 实跑 8 项，**1 项通过、7 项命中预期业务断言失败**，0 错误、0 跳过。证据已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:953)。

| 场景 | 期望 | 实际 |
|---|---|---|
| 默认 XLSX、显式 XLSX、显式 CSV | `200`，读回文件并逐列核对 19 个标准表头，CSV 按 UTF-8 解码 | 3 项均为 `404`，尚未取得文件 |
| 未知格式 `xls`、`pdf` | `400` | 2 项均为 `404` |
| 教师下载、分析员跨范围下载 | `403`，无模板附件 | 2 项均为 `404` |
| 未登录下载 | `401`，不调用下载授权检查 | 通过 |

7 项红灯均源于数据服务尚未注册模板下载端点。本次仅新增 [MockMvc 契约测试](/home/neil/Projects/forcast_system/backend/data-service/src/test/java/com/yt/data/controller/ImportTemplateControllerTest.java:53) 并更新任务记录，`spec.md`、`plan.md` 无需更新文档。

下一项为 **T125**，实现授权下载端点并复跑这 7 项红灯。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 54 -->
### 54. 用户 · 2026-12-07 11:50:21

按同一执行协议继续完成 T125。实现模板下载端点，按当前 JWT 和 scopeId 校验 DOWNLOAD_TEMPLATE 权限，复用解析器的标准目标字段字典，默认返回 XLSX，显式指定 csv 时返回 UTF-8 CSV。未知格式返回 400，越权返回 403 且不返回文件。复跑 ImportTemplateControllerTest，确认 T124 的 7 项红灯转绿、8 项全部通过，再回归 data-service，并把结果记录到 tasks.md。


---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 55 -->
### 55. Codex 进度 · 2026-12-07 11:50:25

我会先复现 T124 的 7 项红灯，再接入 `DOWNLOAD_TEMPLATE` 授权检查和标准表头字典。定向测试会读回两种文件、核对 19 列表头；通过后再运行 `data-service` 全量回归，并把两组结果记入 `tasks.md`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 56 -->
### 56. Codex 进度 · 2026-12-07 11:51:41

已复现 T124 的 7 项失败，均为端点尚未注册导致的 `404`。我会让端点先按当前 JWT 和请求范围校验权限，授权通过后才生成附件；XLSX 和 CSV 都直接遍历解析器已有的标准字段字典。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 57 -->
### 57. Codex 进度 · 2026-12-07 11:52:34

`ImportTemplateControllerTest` 原有 8 项已全部通过。默认 XLSX、显式 XLSX 和 UTF-8 CSV 都能读回相同的 19 个表头，未知格式返回 `400`，两种越权请求均返回 `403` 且无附件。现在正在独立环境中运行 `data-service clean verify`。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 58 -->
### 58. Codex 进度 · 2026-12-07 11:53:20

通过 HTTPS 入口实测时，已授权分析员下载模板仍收到 `404`。原因是 Nginx 白名单缺少 `import-template`，请求没有到达网关。我会按 `plan.md` §3 补上这条模板路径，再从同一入口复验下载和越权拒绝。

---

<!-- codex-export 01a24e51-ddb0-7d41-84de-8fb9406d26f0 59 -->
### 59. Codex 回复 · 2026-12-07 11:55:20

**[x] T125 已完成。** 模板下载端点按当前 JWT 和请求的 `scopeId` 校验 `DOWNLOAD_TEMPLATE` 权限。授权通过后，默认下载 XLSX，指定 `format=csv` 下载 UTF-8 CSV。两种格式均使用解析器的标准目标字段字典，读回的 19 个表头顺序一致。

| 验证 | 结果 |
|---|---|
| `ImportTemplateControllerTest` | 先复现 T124 的 7 项红灯，改动后 **8/8 通过**。未知格式返回 `400`，越权返回 `403` 且无附件，未登录返回 `401`。 |
| HTTPS 下载 | 实测发现 Nginx 白名单缺少模板路径。补入该路径后，经网关成功下载两种附件，独立读回均只有一行标准表头。 |
| `data-service clean verify` | **295/295 通过**，0 失败、0 错误、0 跳过。 |

结果已记录到 [tasks.md](/home/neil/Projects/forcast_system/tasks.md:960)。`spec.md`、`plan.md` 无需更新文档。下一项为 **T126**，编写上传建批契约的红灯测试。
