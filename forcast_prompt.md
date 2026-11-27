软数智云判断

```
你是行业分类识别助手。
输入JSON数组：{dynamicJson}
字段说明：
- id：公司编码
- companyName：公司名称

任务规则：
判断每家公司是否属于【企业软件、数据服务、人工智能、云计算】相关企业：符合则 aiFlag = 1，不符合则 aiFlag = 0。

输出硬性要求：
1. 只返回标准JSON，不要额外解释、不要markdown、不要注释；
2. 返回数组内每个对象必须保留原 id、companyName，追加 aiFlag 字段；
3. aiFlag 类型为数字（0/1），不要字符串；
4. 严格JSON格式，不能有多余逗号。
```

dynamicJson：[
  {
    **"id"**: **"id1"**,
    **"companyName"**: **"微步在线"**
  },
  {
    **"id"**: **"id2"**,
    **"companyName"**: **"游卡"**
  }
]



导入映射：

```
你是字段映射专家。
输入：{dynamicJson}
说明：
1. databaseFields：系统标准字段字典，key是标准编码，value是编码对应的中文名称。
2. headers：外部文件表头数组，需要对每一个表头做映射匹配。

匹配规则：
1. 优先全文精确匹配表头中文和databaseFields里的value：
   - 匹配成功：matchType="完全匹配"，level="100%"，status="已映射"
2. 无精确匹配时，使用语义相似度匹配：
   - 【强制约束】语义匹配只能从 databaseFields 存在的key中选择，禁止编造不存在的databseFieldKey；
   - 找到语义最接近的标准字段：matchType="AI 语义匹配"，level输出0~100%之间合理置信百分比，status="已映射"
3. 找不到任何可匹配的标准字段：
   - matchType="待确认"，level="-"，status="待映射"

输出强制要求：
- 只返回标准JSON数组，禁止任何解释、备注、markdown、额外文字；
- 数组内每个对象固定结构：
{
    "mappingField": "外部表头",
    "databseFieldKey": "匹配到的标准编码",
    "databseFieldValue": "匹配编码对应的中文名称",
    "matchType": "",
    "level": "",
    "status": ""
}
- 每个headers里的表头必须单独生成一条，顺序保持headers顺序；
- level是字符串类型，带百分号；无匹配时固定为"-"；
- databseFieldKey、databseFieldValue必须成对来自databaseFields，不能自行构造。
```

dynamicJson：

{ "databaseFields": { "companyName": "公司名称", "jobName": "岗位名称", "industry": "行业", "salary": "薪资", "workLocation": "工作地点", "workExperience": "工作年限", "ageRequirement": "年龄要求", "languageRequirement": "语言要求", "jobType": "职位类型", "educationRequirement": "学历要求", "majorRequirement": "专业要求", "genderRequirement": "性别要求", "publishDate": "发布日期", "jd": "岗位描述", "recruitmentReq": "招聘需求" }, "headers": [ "薪资范围", "企业名称", "发布日期", "工作地点" ,"南京仙林"] }



建议

```
你是职业教育课程体系分析师。
输入包含一段JSON数据，JSON内包含：
1. recommendedTypes：本次分析需要产出建议的范围，可选值：专业方向、课程内容、知识技能点；
2. notes：附加补充说明，有值则分析时必须参考；
3. jobs：外部招聘岗位数据集，jobId岗位编码、jobName岗位名称、jd岗位详情、skills岗位映射的标准技能标签；
4. courseSystem：本校现有课程体系，courseSystemId体系编码、majorName专业名称、remark专业备注；courses课程列表，每门课包含courseId、courseName、outline课程大纲、positioning课程定位；skillPoints课程技能点，spId、spName技能点名、goal能力目标、skills技能标签。

分析规则严格遵守：
1. 如果 recommendedTypes 包含【专业方向】：
   分析对象：courseSystem所属专业方向。
   输出建议类型：新增/调整/合并/裁撤专业方向；
   调整依据必须包含：对应岗位数量、岗位增长占比、岗位增速、现有课程体系对目标岗位的技能覆盖率；
2. 如果 recommendedTypes 包含【课程内容】：
   分析对象：courseSystem.courses 单门课程；
   优先匹配 jobs.skills 和 skillPoints.skills；
   输出建议类型：新增课程、删减课程、调整课程大纲/定位；
   调整依据必须包含：课程内容陈旧度、岗位技能匹配缺口；
3. 如果 recommendedTypes 包含【知识技能点】：
   分析对象：courseSystem.courses.skillPoints；
   优先匹配 jobs.skills 和 skillPoints.skills；
   输出建议类型：新增技能点、修改技能点能力目标、移除过时技能点；
   调整依据必须包含：建议新增/修改/移除的技能点清单、岗位技能缺口；

输出格式强制为JSON数组，不输出任何多余解释、前言、markdown、注释，只返回JSON：
数组内每一项结构：
{
    "recommendedType": "专业方向 / 课程内容 / 知识技能点",
    "level": "高优先级 / 中优先级 / 低优先级",
    "title": "建议简短标题",
    "desc": "详细建议描述，写清楚做什么、落地方式",
    "accordingTo": [
        "依据1",
        "依据2"
    ]
}

优先级判定规则：
高优先级：岗位缺口大、当前课程完全缺失核心技能，直接影响学生就业匹配；
中优先级：部分技能匹配不足，课程存在内容滞后，需要迭代优化；
低优先级：属于加分技能、小众岗位需求，可选增补，不强制改造。

下面是本次分析的输入JSON：
{dynamicJson}
```

dynamicJson：

{
  **"recommendedTypes"**: [
    **"专业方向"**,
    **"课程内容"**,
    **"知识技能点"**
  ],
  **"notes"**: **""**,
  **"jobs"**: [
    {
      **"jobId"**: **"1"**,
      **"jobName"**: **"运维值班工程师"**,
      **"jd"**: **"负责数据中心全区域内整体安防、基础设施及授权/交付等7x24实时监控负责组织当班例行作业、其它配合等工作实施负责数据中心基础设施运行工况管理与设备运行档案信息更新负责对异常事件、故障及重大事故的一次对应、上报、升级跟踪负责数据中心（含周边外围）环境卫生、运输/消防通道清洁工作负责数据中心内部参观相关准备工作负责客户日报及异常报告的编制与交付负责当班相关工作记录审核与总结，班次交接管理，填写日报表负责数据中心应急事件对应、处置负责例行作业统计、记录、跟踪岗位要求（学历、年龄、经验、素质等方面）：中专及以上学历，电气、自动控制、空调等相关专业优先；高低压电工证、空调证，有厂务、动力设施1年以上工作经验；能够检查监督设备定期巡检工作，能够完成设备定期巡检工作，发现并处理问题；熟悉监控系统的使用，能够根据监控系统报警提示定位故障位置；能够在专业工程师指导下，对基础设施设备进行维护操作。发生重大突发事件时，能够按照应急预案进行故障处置。了解设备定期维护的操作流程；了解设备的工作原理及简单结构；能执行维护作业计划，配合完成各种维护测试。能够掌握机房安全常识并及时发现安全事故隐患；能够做到安全操作并及时处理一般安全故障；能够做到安全用电，注意防火；能够正确使用消防器材"**
    },
    {
      **"jobId"**: **"2"**,
      **"jobName"**: **"java高级开发工程师"**,
      **"jd"**: **"1.参与和负责项目需求的系统设计和程序开发等工作；2.负责系统实施评估，核心功能的架构与代码开发；3.编写详细设计说明书；任职要求：1、快速到岗优先，本科及以上学历（学信网可查）；2、5年及以上Java软件开发经验，基础扎实条件优异者可适当放宽；熟悉银行业务，有信贷业务系统相关开发经验优先；3、熟悉Spring boot, MVC, Security等spring体系开发框架，熟悉Mybatis等开发技术，了解微服务系统结构；4、可在Oracle等关系型数据库熟练的进行业务开发和数据库表结构设计；5、熟悉Linux操作系统，及其常用的Apache, Niginx, Tomcat服务的使用，以及Shell脚本的编写；6、具有出色的开发设计能力、设计模式实现能力和良好的编程规范；7、具有良好的沟通能力和团队合作精神，能按时完成规定的工作；8、有过Redis、eureka等非关系型存储的开发经验；9、熟悉JVM的性能调优和系统优化；10、对分布式服务、数据库分库分表有过相关开发经验；11、熟悉AngularJS前端的，加分项。"**,
      **"skills"**: [
        **"java"**,
        **"web"**,
        **"微服务"**
      ]
    },
    {
      **"jobId"**: **"3"**,
      **"jobName"**: **"前端开发工程师"**,
      **"jd"**: **"岗位职责：•与PM、UX/UI沟通程式开发流程与细节，协助规划功能架构以及开发时程•开发稳定、容易维护并注重开发过程和品质•与后端工程师沟通API规格、串接•能够熟练对H5-app进行封装发布任职必要条件：•熟悉cordova、ionic等混合应用开发模式，熟悉跨平台（ios、android）的移动app前端开发•熟练Angular 5、ES6编程•熟悉HTTP Post/Get/Put/Delete + JSON接口解析开发•熟悉Git操作•具有良好的沟通表达能力，较强的动手和逻辑分析能力•具有良好的学习能力和态度•有较好的沟通交流能力及团队合作意识，责任心强，有积极主动的工作态度  任职加分条件：•移动端原生开发经验•对于用户体验经验丰富•具备一定审美能力•对性能，缓存，安全性的优化，有丰富的经验"**,
      **"skills"**: [
        **"前端"**,
        **"Angular"**,
        **"微服务"**
      ]
    }
  ],
  **"courseSystem"**: {
    **"courseSystemId"**: **"KCSYS0011111"**,
    **"majorName"**: **"软件工程专业"**,
    **"remark"**: **"依据 2027 版人才培养方案修订，新增 AI 应用方向"**,
    **"courses"**: [
      {
        **"courseId"**: **"KC001"**,
        **"courseName"**: **"软件工程"**,
        **"outline"**: **"完成本课程学习后，学习者能够达到以下可观测、可检验的行为目标：能准确区分软件危机的典型表现，结合中国软件工程发展案例分析大型软件项目中工程化思想的应用场景，对复杂软件开发方案的不合理之处提出可落地的改进思路能按照软件工程规范，使用结构化分析、面向对象UML建模的方法，完整表达中小型软件项目的需求分析与设计解决方案，输出符合行业标准的开发文档能通过访谈、场景梳理等方式从用户诉求中提取有效需求，明确软件系统的设计边界与核心目标，输出可用于后续开发的需求规格说明书能独立梳理瀑布、增量、敏捷等常见开发模型的适用场景，根据不同项目的周期、规模选择适配的开发流程，完成基础的软件项目进度规划"**,
        **"positioning"**: **"面向软件工程、智能应用开发等岗位群，培养学生运用工程化方法完成需求分析、系统设计、开发实现、测试验证与部署运维的能力；强化 AI 协同开发规范、代码质量与软件工程伦理意识。"**,
        **"skillPoints"**: [
          {
            **"spId"**: **"sp1"**,
            **"spName"**: **"软件需求分析与建模"**,
            **"goal"**: **"能运用用例、用户故事与领域模型表达并验证需求"**,
            **"skills"**: [
              **"需求分析"**,
              **"UML"**
            ]
          },
          {
            **"spId"**: **"sp2"**,
            **"spName"**: **"软件体系结构与设计模式"**,
            **"goal"**: **"能针对业务场景选择分层、微服务等架构并说明权衡"**,
            **"skills"**: [
              **"微服务"**,
              **"设计模式"**
            ]
          },
          {
            **"spId"**: **"sp3"**,
            **"spName"**: **"云原生部署与可观测性"**,
            **"goal"**: **"能完成容器化部署、日志追踪与基础性能监控"**,
            **"skills"**: [
              **"K8s"**,
              **"可观测性"**
            ]
          }
        ]
      },
      {
        **"courseId"**: **"KC002"**,
        **"courseName"**: **"数据结构与算法"**,
        **"outline"**: **"本课程是计算机科学与技术专业的一门专业教育必修课程，目的是训练学生对目标问题的数据结构的抽象能力和算法的运用能力。要求学生对问题抽象出数据结构，并对该数据结构进行各类基本操作，如增加、删除、遍历、排序，查找等基本功能，设计解决问题的关键算法，编制可靠高效的程序。学习完《数据结构与算法（上）》、《数据结构与算法（下）》理论课程之后，将理论知识用于编程实践，用数据结构和算法解决应用问题，为《数据库原理及应用》《操作系统原理与实现》等后继课程的学习，和将来进行软件开发以及解决各行业复杂工程问题打下良好的程序设计基础。可以利用在线判题系统作为设计和验收平台，客观判定学生课程设计成绩。 "**,
        **"positioning"**: **"数据结构与算法课程是计算机科学与技术的学科基础课程，也是是计算机图形学、计算机网络、编译原理、计算机操作系统等后续课程的基础理论之一，其应用范围也早已扩展到图像处理与模式识别、海量数据挖掘、科学数据处理、复杂网络分析等许多计算机前沿领域。"**,
        **"skillPoints"**: [
          {
            **"spId"**: **"sp4"**,
            **"spName"**: **"线性结构‌"**,
            **"goal"**: **"重点理解连续内存 vs 指针连接的差异，以及各自在插入、删除、访问时的复杂度表现"**,
            **"skills"**: [
              **"算法"**,
              **"数据结构"**
            ]
          },
          {
            **"spId"**: **"sp5"**,
            **"spName"**: **"树形结构"**,
            **"goal"**: **"重点掌握树的遍历（前序、中序、后序、层序）、BST 的查找/插入/删除逻辑，以及堆的上滤和下滤操作"**,
            **"skills"**: [
              **"算法"**,
              **"数据结构"**
            ]
          },
          {
            **"spId"**: **"sp6"**,
            **"spName"**: **"‌散列结构‌"**,
            **"goal"**: **"理解哈希函数设计、冲突处理（链地址法、开放定址法）和负载因子对性能的影响"**,
            **"skills"**: [
              **"算法"**,
              **"数据结构"**
            ]
          }
        ]
      }
    ]
  }
}



岗位原始标签

```
你是招聘岗位技能标签抽取助手。
输入JSON数组：{dynamicJson}
字段说明：
- jobId、jobName：本条招聘记录的编码、岗位名称。
- jd：获准用于 AI 处理的脱敏岗位文本，含职责、任职要求或技能要求。
- sourceTags：可选，招聘网站提供的“职位标签”原文。

任务规则：
1. 逐岗从 jd 中提取三类原始标签：语言、方法或技术知识归“技能”；软件、框架、平台或设备归“工具”；可执行的工作任务归“工程能力”，保留动作和对象，例如“参与产品需求的评审”。rawTag 保留来源写法，此步不统一大小写、缩写或译名。
2. 同一句列出多项技术时逐项抽取，共用能说明关系的 evidence。证据要保留“至少一门”“优先”“或”等条件，不能把可选项改成全部必备。重复提及的同一原词同义项保留一条；排除被否定的要求。
3. sourceTags 只作线索，必须回到 jd 核对。例：“AE、AE经理、客户经理”出现在新媒体营销岗位时，不能据此提取视频制作软件 AE。岗位名、专业名称、学历、年限、福利、招聘人数均不能单独证明一项能力。

输出硬性要求：
1. 只返回标准JSON数组，无解释、Markdown、注释或多余逗号。每条输入按原序输出一次，原样保留 jobId、jobName，追加 status、rawTags。
2. rawTags 中每项只含 rawTag、type、evidence；type 取上述三类之一，rawTag 和 evidence 均逐字摘自 jd，evidence 仅取足以核对要求的连续片段。
3. 有标签时 status 为“抽取完成”；有效正文无标签时为“抽取完成，无结果”；jd 缺失或空白时为“岗位文本缺失”。后两种均返回空数组 []。
```

样本字段对照：A、B、C、E 表取“职位描述”，D 表取“岗位职责”，G 表取“岗位描述”。F 表取“职位描述”，也可用“职位简述”中补充的职责或要求。各表的“岗位”对应 jobName，B 表另有“职位标签”。下例截自样本工作簿 A 表第 5 行、C 表第 5 行、G 表第 13 行；jobId 为示例行标识。

dynamicJson：

```json
[
  {"jobId": "A5", "jobName": "Java开发工程师", "jd": "熟悉java等编程语言，熟悉SpringBoot、SpringCloud等后端框架"},
  {"jobId": "C5", "jobName": "测试工程师（平台）", "jd": "参与产品需求的评审"},
  {"jobId": "G13", "jobName": "网络运维", "jd": "有工作经验。专科学历以上。"}
]
```

预期输出：

```json
[
  {"jobId": "A5", "jobName": "Java开发工程师", "status": "抽取完成", "rawTags": [{"rawTag": "java", "type": "技能", "evidence": "熟悉java等编程语言"}, {"rawTag": "SpringBoot", "type": "工具", "evidence": "熟悉SpringBoot、SpringCloud等后端框架"}, {"rawTag": "SpringCloud", "type": "工具", "evidence": "熟悉SpringBoot、SpringCloud等后端框架"}]},
  {"jobId": "C5", "jobName": "测试工程师（平台）", "status": "抽取完成", "rawTags": [{"rawTag": "参与产品需求的评审", "type": "工程能力", "evidence": "参与产品需求的评审"}]},
  {"jobId": "G13", "jobName": "网络运维", "status": "抽取完成，无结果", "rawTags": []}
]
```

标准标签映射

```
你是岗位技能标准标签映射助手。
输入JSON对象：{dynamicJson}
字段说明：
- jobs：上一步成功处理的岗位结果，含 jobId、jobName、rawTags。每个原始标签均带类型和岗位原文依据。
- standardTags：本次可用的已确认标签字典。id 为标准编码，name 为标准名称，type 为类型，aliases 为已确认别名数组。

任务规则：
1. 按岗位、按原始标签逐项匹配。先核对类型与原文语境，再比较标准名和已确认别名。忽略不改变含义的大小写或空格差异；其他表述只有在能力、对象及要求的具体程度均等价，且唯一对应时才能匹配。
2. 明确原文依据与唯一字典项同时成立，标“已映射”。例：框架语境下 SpringBoot 可匹配 Spring Boot；SpringCloud 即使与其同时出现，也不能映射到 Spring Boot。
3. 字典未收录、新词、歧义或只能推断关联时，标“待复核”，写明疑点。不得编造标准编码、用上位概念兜底，或把同一缩写在不同岗位中的结论相互套用。待复核项经人工确认后方可进入正式分析。

输出硬性要求：
1. 只返回标准JSON数组，无解释、Markdown、注释或多余逗号。原样保留 jobId、jobName，追加 mappings；岗位和标签均与输入顺序、数量一致，空标签对应 []。
2. mappings 每项保留原 rawTag、type、evidence，追加 status、standardId、standardName、reason。已映射时编码和名称成对取自同一字典项，reason 为 ""；待复核时两者均为 JSON null，reason 为具体原因。
```

下例直接使用上一节的三个岗位结果。standardTags 是演示字典；特意只收录一个 Spring 框架，以展示缺词时如何保留原始证据。

dynamicJson：

```json
{
  "jobs": [
    {
      "jobId": "A5",
      "jobName": "Java开发工程师",
      "status": "抽取完成",
      "rawTags": [
        {
          "rawTag": "java",
          "type": "技能",
          "evidence": "熟悉java等编程语言"
        },
        {
          "rawTag": "SpringBoot",
          "type": "工具",
          "evidence": "熟悉SpringBoot、SpringCloud等后端框架"
        },
        {
          "rawTag": "SpringCloud",
          "type": "工具",
          "evidence": "熟悉SpringBoot、SpringCloud等后端框架"
        }
      ]
    },
    {
      "jobId": "C5",
      "jobName": "测试工程师（平台）",
      "status": "抽取完成",
      "rawTags": [
        {
          "rawTag": "参与产品需求的评审",
          "type": "工程能力",
          "evidence": "参与产品需求的评审"
        }
      ]
    },
    {
      "jobId": "G13",
      "jobName": "网络运维",
      "status": "抽取完成，无结果",
      "rawTags": []
    }
  ],
  "standardTags": [
    {
      "id": "S01",
      "name": "Java",
      "type": "技能",
      "aliases": []
    },
    {
      "id": "T01",
      "name": "Spring Boot",
      "type": "工具",
      "aliases": [
        "SpringBoot"
      ]
    },
    {
      "id": "E01",
      "name": "需求评审",
      "type": "工程能力",
      "aliases": [
        "参与产品需求的评审"
      ]
    }
  ]
}
```

预期输出：

```json
[
  {"jobId": "A5", "jobName": "Java开发工程师", "mappings": [{"rawTag": "java", "type": "技能", "evidence": "熟悉java等编程语言", "status": "已映射", "standardId": "S01", "standardName": "Java", "reason": ""}, {"rawTag": "SpringBoot", "type": "工具", "evidence": "熟悉SpringBoot、SpringCloud等后端框架", "status": "已映射", "standardId": "T01", "standardName": "Spring Boot", "reason": ""}, {"rawTag": "SpringCloud", "type": "工具", "evidence": "熟悉SpringBoot、SpringCloud等后端框架", "status": "待复核", "standardId": null, "standardName": null, "reason": "字典无对应框架"}]},
  {"jobId": "C5", "jobName": "测试工程师（平台）", "mappings": [{"rawTag": "参与产品需求的评审", "type": "工程能力", "evidence": "参与产品需求的评审", "status": "已映射", "standardId": "E01", "standardName": "需求评审", "reason": ""}]},
  {"jobId": "G13", "jobName": "网络运维", "mappings": []}
]
```

AI 协作岗位

```
你是 AI 协同开发岗位识别助手。
输入JSON数组：{dynamicJson}
字段说明：
- jobId、jobName：本条招聘记录的编码、岗位名称。
- jd：获准用于 AI 处理的脱敏岗位职责和任职要求。

任务规则：
1. 针对每条招聘记录，判断用人方是否明确要求或优先考虑由人员借助 AI 完成软件工程任务。正文须能同时回答“人借助 AI 做什么”和“用在哪项工作中”，例如借助 AI 澄清需求、生成代码、评审变更、设计测试或分析故障。符合则 aiCollabFlag = 1，status = “有协作要求”。
2. 正文说明了具体工作，却未提到 AI 参与该工作，aiCollabFlag = 0，status = “未见协作要求”。企业属于软数智云、岗位开发 AI 产品、训练模型、使用普通自动化工具或与算法团队协作，均不能单独命中。明确排除使用 AI 的任务也不能作为正例。
3. jd 缺失、仅列学历年限，或只说“熟悉 AI 工具”却没有工作任务时，aiCollabFlag = 0，status = “待核实”。此处 0 表示本次未识别到明确协作要求；待核实项应单列，不并入已判定的负例。

输出硬性要求：
1. 只返回标准JSON数组，无解释、Markdown、注释或多余逗号。每条输入按原序输出一次，原样保留 jobId、jobName，追加 aiCollabFlag、status、evidence。
2. aiCollabFlag 只取数字 0 或 1。evidence 摘录能核对判断的最短连续原文，保留“优先”等限定词；没有相关片段时返回 ""。
```

本节采用需求书中软件工程专业“AI 协同开发方向”的口径。A25 和 G13 为样本原文节选；DEMO1 沿用 C 表第 5 行的岗位名，职责为合成正例。

dynamicJson：

```json
[
  {"jobId": "A25", "jobName": "图像算法研究员", "jd": "从事医疗图像算法的研究开发工作"},
  {"jobId": "DEMO1", "jobName": "测试工程师（平台）", "jd": "优先考虑能使用 AI 助手根据需求生成测试用例，并逐条复核预期结果的候选人。"},
  {"jobId": "G13", "jobName": "网络运维", "jd": "有工作经验。专科学历以上。"}
]
```

预期输出：

```json
[
  {"jobId": "A25", "jobName": "图像算法研究员", "aiCollabFlag": 0, "status": "未见协作要求", "evidence": "从事医疗图像算法的研究开发工作"},
  {"jobId": "DEMO1", "jobName": "测试工程师（平台）", "aiCollabFlag": 1, "status": "有协作要求", "evidence": "优先考虑能使用 AI 助手根据需求生成测试用例，并逐条复核预期结果的候选人。"},
  {"jobId": "G13", "jobName": "网络运维", "aiCollabFlag": 0, "status": "待核实", "evidence": ""}
]
```
