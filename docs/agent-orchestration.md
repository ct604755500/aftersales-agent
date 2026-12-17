# 一次售后对话如何执行

[查看 v2 编排图、三份提示词和验证步骤](售后Agent编排与提示词说明.md)

从 [ConversationService.execute](../src/main/java/com/lanhao/care/application/conversation/ConversationService.java) 开始读，向前看身份和会话，向后看规则答复或模型推理。编排写在 Java 中。用户先选助手版本，意图分析负责解释该轮诉求，没有按意图自动切换主 Agent 的路由器。

## 1. 跟着一个请求走

以本地样例账号 client 使用 care 提问“三号车间请帮我申请维修和退款”为例。前端在 [care.js](../src/main/resources/static/care.js) 的 ask 分支提交 release、session、device、content、model 和 credential。release 是发布记录 ID，credential 是密钥引用。登录身份从服务端会话读取。

```mermaid
flowchart TD
    UI[智能助手] --> HTTP[ConversationController]
    HTTP -->|同步 chat| S[ConversationService]
    HTTP -->|事件流 chat/stream| SSE[ChatStream]
    SSE --> S
    S --> V[校验发布版本、模型策略和历史]
    V --> I[IntentAnalyzer 本体与分句规则]
    I --> C[ContextAssembler 预取授权快照]
    C --> D{模型选项}
    D -->|rules| R[直接使用快照中的规则答复]
    D -->|system 或个人配置| E[检索证据并拼接同设备历史]
    E --> M[ModelResolver 解析凭据和计量包装]
    M --> A[AgentEngine 装配 HarnessAgent]
    A --> T[模型可调用只读工具或委派复核]
    T --> A1[最终文本]
    R --> O[ChatResult 答复和结构化计划]
    A1 --> O
    O --> P[核对申请]
    P -->|用户确认后另发请求| W[CaseService.open 事务受理]
```

在 `ContextAssembler.assemble` 内先调用 `IntentAnalyzer.parse`，再按助手类型准备业务数据。

| 推荐断点 | 示例中可以检查什么 |
| --- | --- |
| [ConversationController.stream](../src/main/java/com/lanhao/care/api/conversation/ConversationController.java) | 页面使用 POST /api/chat/stream。同步的 POST /api/chat 与之共用对话服务。 |
| [AgentCatalog.load](../src/main/java/com/lanhao/care/application/catalog/AgentCatalog.java) | 加载指定版本的 Prompt 和 Skill。内部运营助手只允许员工访问。选用其他版本须新建会话。 |
| [IntentAnalyzer.parse](../src/main/java/com/lanhao/care/agent/intent/IntentAnalyzer.java) | 维修、退款都进入 intents 和 drafts，excluded 为空。顺序没有业务含义。 |
| [ContextAssembler.assemble](../src/main/java/com/lanhao/care/application/conversation/ContextAssembler.java) | 先查用户可见设备。当前原文中的唯一明确线索优先于页面选项，未选时才按“这台”等指代使用最近历史。三号车间命中 LH-003。命中多台时按分句记录多个任务，禁止合并提交。 |
| [ConversationService.execute](../src/main/java/com/lanhao/care/application/conversation/ConversationService.java) | 核对并发名额后创建运行记录。rules 跳过检索、模型和 SDK。模型分支执行 composeContext、resolve、answer。 |
| [AgentEngine.answer](../src/main/java/com/lanhao/care/agent/harness/AgentEngine.java) | 模型模式下检查本轮工具、技能仓库和子 Agent 声明。是否实际调用由模型决定，不能根据注册清单推断调用发生过。 |
| [ClaimController.create](../src/main/java/com/lanhao/care/api/complaint/ClaimController.java) | 仅在用户确认后经 POST /api/cases 进入。对话本身不建单。 |

[TaskPlanner](../src/main/java/com/lanhao/care/application/conversation/TaskPlanner.java) 负责把分句映射到对象、动作、原因、目标、约束、所需事实和工作流。历史查询仅从已授权的记录中定位，存在歧义时由用户选择。每次运行将结构化计划保存在 conversation_plan。任务卡可以从历史会话打开，实际提交仍要核查最新事实、企业和版本。

**草稿来自 Java 的 IntentPlan。** 模型模式仅替换答复文本。前端读取 `answer.plan.drafts` 决定是否显示核对按钮，不解析自然语言来执行操作。模型答复和草稿可能不一致，排查时应分别查看原文、plan 和工具记录。

## 2. 本体在哪里，负责什么

[查看 A 至 T 业务对象、表结构和验证步骤](ontology-mapping.md)。

售后本体分为两份。业务概念与关系在 [ontology/business.ttl](../src/main/resources/ontology/business.ttl)，由 [BusinessGraph](../src/main/java/com/lanhao/care/ontology/mapping/BusinessGraph.java) 校验九个语义域、关系两端、允许动作、事实与能力路由。词表入口是 [src/main/resources/ontology.ttl](../src/main/resources/ontology.ttl)。它是 Turtle 格式的 RDF 文件。打包后位于 `BOOT-INF/classes/ontology.ttl`。启动时 [IntentVocabulary](../src/main/java/com/lanhao/care/ontology/mapping/IntentVocabulary.java) 用 Apache Jena 读取类路径资源，建立索引后关闭 RDF 模型。运行中查询 JVM 内存索引。当前各助手版本共用同一份词表，未做按版本持久化或热加载。

| 本体字段 | 以退款为例 | 在程序中的作用 |
| --- | --- | --- |
| `skos:altLabel` 和 `c:kind` | 退钱、退款、退货 → 退款 | 由别名查标准意图。别名不能同时属于不同意图。 |
| `a c:Application` | 退款可成为新申请 | [IntentRules.candidates](../src/main/java/com/lanhao/care/ontology/reasoning/IntentRules.java) 还要检查请求表达和咨询语气。查询、撤回、催办等不会直接变成新申请。 |
| `c:excludes` | 退款与换货互斥 | 加载时建立双向关系。两项同时进入草稿时清空草稿并提示澄清。 |
| `c:requires c:Policy` | 退款需要核对政策 | 售后模型分支启用 WeKnora 后，使用规范化意图检索条款。 |

这是基于 RDF 关系、词表和 Java 规则的有限推理。否定范围、请求语气、设备归属、状态迁移和审批权限分别由代码判断。文件中的 Inquiry、Change 类型用于分类，当前判断新申请资格时只读取 Application。别名按子串匹配，复杂转折、多次改口和未登记说法可能误判。

**修改示例**　若希望把“退还货款”也识别为退款，在 `c:refund` 的 `skos:altLabel` 中增加该别名。同步向 [evaluation.tsv](../src/main/resources/evaluation.tsv) 增加正例“申请退还货款”和反例“能否申请退还货款”。前者应生成退款草稿，后者只识别意图。新增申请类型还要同步 [ServicePolicy.KINDS](../src/main/java/com/lanhao/care/domain/aftersales/ServicePolicy.java)、领域办理规则和页面选项。运行回归、更新用例总数断言后重新构建并重启。修改数据库里的 Prompt 不会改变本体。

## 3. Prompt、Skill、Tool 和子 Agent 如何配合

| 主体 | 指令和技能来源 | 允许的业务能力 |
| --- | --- | --- |
| care | [主指令](../src/main/resources/agents/care/prompt.md) 与 [intake](../src/main/resources/agents/care/skills/intake/SKILL.md) | service_snapshot 读取本次授权快照。复杂退款可以通过 agent_spawn 委派 reviewer。 |
| reviewer | [复核指令](../src/main/resources/agents/care/reviewer.md) 与 [静态声明](../src/main/java/com/lanhao/care/agent/subagent/EvidenceReviewer.java) | 隔离工作区，最多两轮，声明空工具列表。检查证据矛盾和遗漏，无审批权。 |
| insights | [运营指令](../src/main/resources/agents/insights/prompt.md) 与 [portfolio](../src/main/resources/agents/insights/skills/portfolio/SKILL.md) | 仅内部可用，portfolio_counts 返回预先汇总的事项分布和周期统计。 |
| 自定义助手 | 管理员发布的系统指令与 guide 技能 | 选择个人或系统模型。绑定内部文本或 WeKnora 后限制为内部用户，支持注入证据或仅开放 knowledge_lookup 读取本次检索结果。 |

1. **发布时**，新建自定义版本统一写为草稿。管理员先调试，再通过评测中心运行同版本模型测试。ReleaseService 只允许提交最近一次评测通过的版本，启用知识工具还需评测明确要求 knowledge_lookup。技术岗独立审批，审核编号关联不可变评测记录。被驳回的版本保持不可用，后续按新版本送审。AgentCatalog 在空库安装内置 v2，在已有 v1 的库追加 v2。主指令和技能保存到 `agent_release`，同版本重启不覆盖。复核指令按主助手版本读取类路径中的对应文件。
2. **装配时**，[SkillBundle.install](../src/main/java/com/lanhao/care/agent/skill/SkillBundle.java) 将版本中的技能写入本轮临时目录 `bundle/<技能名>/SKILL.md`。[AgentPrompts.system](../src/main/java/com/lanhao/care/agent/prompt/AgentPrompts.java) 把技能名及只读约束加入系统指令。注册技能只代表可以加载，未强制模型每轮调用。
3. **授权时**，[AgentPermissions.configure](../src/main/java/com/lanhao/care/agent/permission/AgentPermissions.java) 同时限制注册工具和 SDK 权限规则。关闭默认工具、动态技能、动态子 Agent、Shell、网络浏览和文件操作。业务工具只返回已准备的数据，重复调用不重新查库。用户上传的附件正文不会自动送给 reviewer。
4. **执行时**，HarnessAgent 最多迭代六轮，单次模型请求最多尝试一次，外层等待上限为 110 秒。[MeteredModel.stream](../src/main/java/com/lanhao/care/agent/hook/MeteredModel.java) 在每次模型订阅时独立建账。一次工具往返可产生多笔推理流水。

## 4. 哪些上下文会进入模型

| 来源 | 读取时机和边界 |
| --- | --- |
| 业务会话 | 按账号和 session 取最近六轮成功问答，再过滤同设备并按时间正序拼接，历史答复每条最多 600 个字符。会话从数据库恢复。 |
| 授权快照 | 当前请求先准备事实。模型通过业务工具取用，规则模式直接使用快照答复。 |
| WeKnora | [EvidenceRetriever.retrieve](../src/main/java/com/lanhao/care/memory/retrieval/EvidenceRetriever.java) 对需要政策的意图检索文档，检索异常记录降级。 |
| OpenViking | 售后模型分支已启用记忆、有设备且意图集合不只包含进度时，读取设备目录 L0，再定向 find。首个合规命中触发 L1 概览和 L2 正文读取。 |
| SDK 工作区 | 每次使用 run 作为 SDK 会话编号。禁用自动工作区上下文、SDK 会话持久化及自动记忆工具。远程模式使用 Redis 工作区。 |
| 压缩 | 开启时阈值 12000 Token，保留最近四条消息。只影响当次推理，不改变数据库历史读取范围或长期记忆检索条件。 |

[MemoryArchiver.archive](../src/main/java/com/lanhao/care/memory/extraction/MemoryArchiver.java) 由主管对已核实设备的结案申请触发，仅归档事项类型、动作与时间。目录为 `viking://~/resources/<namespace>-care/<device>/`。摘要和索引由 OpenViking 服务端生成，实际生成效果需要远端验证。此目录不存放本体文件。

## 5. 如何查证执行路径

- 选择本地规则，输入“申请退款和换货”，检查页面要求澄清。再输入“三号车间请帮我申请维修和退款”，核对两项草稿。确认提交前查售后列表应无新增。运行追踪应显示本地规则，不产生模型流水。
- 有授权模型时新建会话复测。在追踪页检查本轮 run 下的业务快照、实际检索、只读工具与 HarnessAgent 阶段。SSE 的 progress 表示执行阶段，result 才是最终结果。查看消费记录时按 run 关联多次 invocation。现有业务工具回调不覆盖全部 SDK 内部事件，不能仅凭没有业务工具记录断定 reviewer 未运行。
- 用户确认创建后，[CaseService.open](../src/main/java/com/lanhao/care/application/aftersales/CaseService.java) 校验企业归属、幂等请求号和同设备在途冲突。办理由 [ClaimService.act](../src/main/java/com/lanhao/care/application/complaint/ClaimService.java) 和 [ClaimTransition.decide](../src/main/java/com/lanhao/care/domain/complaint/ClaimTransition.java) 负责。到期升级、回访与外部审批对账由 [WorkflowWorker.tick](../src/main/java/com/lanhao/care/workflow/execution/WorkflowWorker.java) 定时处理。它们不依赖模型保持在线。
