# 一次售后对话如何执行

[查看 v3 编排图、三份提示词和验证步骤](售后Agent编排与提示词说明.md)

从 [ConversationService.execute](../src/main/java/com/aftersales/care/application/conversation/ConversationService.java) 开始读，向前看身份和会话，向后看规则答复或模型推理。编排写在 Java 中。用户先选助手版本，意图分析负责解释该轮诉求，没有按意图自动切换主 Agent 的路由器。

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
| [ConversationController.stream](../src/main/java/com/aftersales/care/api/conversation/ConversationController.java) | 页面使用 POST /api/chat/stream。同步的 POST /api/chat 与之共用对话服务。 |
| [AgentCatalog.load](../src/main/java/com/aftersales/care/application/catalog/AgentCatalog.java) | 加载指定版本的 Prompt 和 Skill。内部运营助手只允许员工访问。选用其他版本须新建会话。 |
| [IntentAnalyzer.parse](../src/main/java/com/aftersales/care/agent/intent/IntentAnalyzer.java) | 维修、退款都进入 intents 和 drafts，excluded 为空。顺序没有业务含义。 |
| [ContextAssembler.assemble](../src/main/java/com/aftersales/care/application/conversation/ContextAssembler.java) | 先查用户可见设备。当前原文中的唯一明确线索优先于页面选项，未选时才按“这台”等指代使用最近历史。三号车间命中 LH-003。命中多台时按分句记录多个任务，禁止合并提交。 |
| [ConversationService.execute](../src/main/java/com/aftersales/care/application/conversation/ConversationService.java) | 核对并发名额后创建运行记录。rules 跳过检索、模型和 SDK。模型分支执行 composeContext、resolve、answer。 |
| [AgentEngine.answer](../src/main/java/com/aftersales/care/agent/harness/AgentEngine.java) | 模型模式下检查本轮工具、技能仓库和子 Agent 声明。是否实际调用由模型决定，不能根据注册清单推断调用发生过。 |
| [ClaimController.create](../src/main/java/com/aftersales/care/api/complaint/ClaimController.java) | 仅在用户确认后经 POST /api/cases 进入。对话本身不建单。 |

[TaskPlanner](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java) 负责把分句映射到对象、动作、原因、目标、约束、所需事实和工作流。历史查询仅从已授权的记录中定位，存在歧义时由用户选择。每次运行将结构化计划保存在 conversation_plan。任务卡可以从历史会话打开，实际提交仍要核查最新事实、企业和版本。

**草稿来自 Java 的 IntentPlan。** 模型模式仅替换答复文本。前端读取 `answer.plan.drafts` 决定是否显示核对按钮，不解析自然语言来执行操作。模型答复和草稿可能不一致，排查时应分别查看原文、plan 和工具记录。

## 2. 本体在哪里，负责什么

[查看 A 至 T 业务对象、表结构和验证步骤](ontology-mapping.md)。

售后本体分为两份。业务概念与关系在 [ontology/business.ttl](../src/main/resources/ontology/business.ttl)，由 [BusinessGraph](../src/main/java/com/aftersales/care/ontology/mapping/BusinessGraph.java) 校验九个语义域、关系两端、允许动作、事实与能力路由。词表入口是 [src/main/resources/ontology.ttl](../src/main/resources/ontology.ttl)。它是 Turtle 格式的 RDF 文件。打包后位于 `BOOT-INF/classes/ontology.ttl`。启动时 [IntentVocabulary](../src/main/java/com/aftersales/care/ontology/mapping/IntentVocabulary.java) 用 Apache Jena 读取类路径资源，建立索引后关闭 RDF 模型。运行中查询 JVM 内存索引。当前各助手版本共用同一份词表，未做按版本持久化或热加载。

| 本体字段 | 以退款为例 | 在程序中的作用 |
| --- | --- | --- |
| `skos:altLabel` 和 `c:kind` | 退钱、退款、退货 → 退款 | 由别名查标准意图。别名不能同时属于不同意图。 |
| `a c:Application` | 退款可成为新申请 | [IntentRules.candidates](../src/main/java/com/aftersales/care/ontology/reasoning/IntentRules.java) 还要检查请求表达和咨询语气。查询、撤回、催办等不会直接变成新申请。 |
| `c:excludes` | 退款与换货互斥 | 加载时建立双向关系。两项同时进入草稿时清空草稿并提示澄清。 |
| `c:requires c:Policy` | 退款需要核对政策 | 售后模型分支启用 WeKnora 后，使用规范化意图检索条款。 |

这是基于 RDF 关系、词表和 Java 规则的有限推理。否定范围、请求语气、设备归属、状态迁移和审批权限分别由代码判断。文件中的 Inquiry、Change 类型用于分类，当前判断新申请资格时只读取 Application。别名按子串匹配，复杂转折、多次改口和未登记说法可能误判。

**修改示例**　若希望把“退还货款”也识别为退款，在 `c:refund` 的 `skos:altLabel` 中增加该别名。同步向 [evaluation.tsv](../src/main/resources/evaluation.tsv) 增加正例“申请退还货款”和反例“能否申请退还货款”。前者应生成退款草稿，后者只识别意图。新增申请类型还要同步 [ServicePolicy.KINDS](../src/main/java/com/aftersales/care/domain/aftersales/ServicePolicy.java)、领域办理规则和页面选项。运行回归、更新用例总数断言后重新构建并重启。修改数据库里的 Prompt 不会改变本体。

客服和管理员从“服务运营 → 本体与能力”维护关系和状态，技术岗独立审核。随包 TTL 提供初始定义。数据库记录已批准的覆盖项，任务计划记录采用的发布号。完整业务图可导出为 TTL。意图别名留在版本库。详见[维护和回退](ontology-mapping.md#生产环境里如何变更)。

## 3. Prompt、Skill、Tool 和子 Agent 如何配合

| 主体 | 指令和技能来源 | 允许的业务能力 |
| --- | --- | --- |
| care | [主指令](../src/main/resources/agents/care/prompt.md) 与 [intake](../src/main/resources/agents/care/skills/intake/SKILL.md) | service_snapshot 读取本次授权快照。复杂退款可以通过 agent_spawn 委派 reviewer。 |
| reviewer | [复核指令](../src/main/resources/agents/care/reviewer.md) 与 [静态声明](../src/main/java/com/aftersales/care/agent/subagent/EvidenceReviewer.java) | 隔离工作区，最多两轮，声明空工具列表。检查证据矛盾和遗漏，无审批权。 |
| insights | [运营指令](../src/main/resources/agents/insights/prompt.md) 与 [portfolio](../src/main/resources/agents/insights/skills/portfolio/SKILL.md) | 仅内部可用，portfolio_counts 返回预先汇总的事项分布和周期统计。 |
| 自定义助手 | 管理员发布的系统指令与 guide 技能 | 选择个人或系统模型。绑定内部文本或 WeKnora 后限制为内部用户，支持注入证据或仅开放 knowledge_lookup 读取本次检索结果。 |

1. **发布时**，新建自定义版本统一写为草稿。管理员先调试，再通过评测中心运行同版本模型测试。ReleaseService 只允许提交最近一次评测通过的版本，启用知识工具还需评测明确要求 knowledge_lookup。技术岗独立审批，审核编号关联不可变评测记录。被驳回的版本保持不可用，后续按新版本送审。AgentCatalog 在空库安装内置 v3，在只有旧版的库追加 v3。主指令和技能保存到 `agent_release`，同版本重启不覆盖。复核指令按主助手版本读取类路径中的对应文件。
2. **装配时**，[SkillBundle.install](../src/main/java/com/aftersales/care/agent/skill/SkillBundle.java) 将版本中的技能写入本轮临时目录 `bundle/<技能名>/SKILL.md`。[AgentPrompts.system](../src/main/java/com/aftersales/care/agent/prompt/AgentPrompts.java) 把技能名及只读约束加入系统指令。注册技能只代表可以加载，未强制模型每轮调用。
3. **授权时**，[AgentPermissions.configure](../src/main/java/com/aftersales/care/agent/permission/AgentPermissions.java) 同时限制注册工具和 SDK 权限规则。关闭默认工具、动态技能、动态子 Agent、Shell、网络浏览和文件操作。业务工具只返回已准备的数据，重复调用不重新查库。用户上传的附件正文不会自动送给 reviewer。
4. **执行时**，HarnessAgent 最多迭代六轮，单次模型请求最多尝试一次，外层等待上限为 110 秒。[MeteredModel.stream](../src/main/java/com/aftersales/care/agent/hook/MeteredModel.java) 在每次模型订阅时独立建账。一次工具往返可产生多笔推理流水。

### 同一个页面怎样切换返回方式

`POST /api/chat` 始终执行 call。网页用 `POST /api/chat/stream`。配置 `app.agent.response-mode` 为 `flux` 时，ChatStream 在虚拟线程发起一次请求，AgentEngine 消费 SDK 的 `streamEvents`。每次主助手开始新一轮推理时用 `reset` 清除旧预览，只把主助手正文变更作为 `delta` 发给页面。思考块、子助手事件和工具参数均不进入预览。只接收一次最终结果，缺失或重复时失败。

设置 `APP_AGENT_RESPONSE_MODE=call` 并重启，网页保留 `progress` 和最终 `result` 或 `failure`。连接断开后服务端继续处理，恢复时先查历史与消费记录，避免重复推理。反向代理应关闭此路径的响应缓冲，读取超时应覆盖 SSE 的 150 秒。

## 4. 哪些上下文会进入模型

| 来源 | 读取时机和边界 |
| --- | --- |
| 业务会话 | 按账号和 session 取最近六轮成功问答，再过滤同设备并按时间正序拼接，历史答复每条最多 600 个字符。会话从数据库恢复。 |
| 授权快照 | 当前请求先准备事实。模型通过业务工具取用，规则模式直接使用快照答复。 |
| WeKnora | [EvidenceRetriever.retrieve](../src/main/java/com/aftersales/care/memory/retrieval/EvidenceRetriever.java) 按 ontology.ttl 中配置的固定问题分别检索各类政策。单项失败记录降级，其他主题保留已有证据。 |
| OpenViking | 售后模型分支已启用记忆、有设备且意图集合不只包含进度时，读取设备目录 L0，再定向 find。首个合规命中触发 L1 概览和 L2 正文读取。 |
| SDK 工作区与状态 | 每次使用 `run` 作为 SDK 会话编号。工作区上下文、自动记忆工具和 SDK 转录关闭。本地每轮给 SDK 分配独立内存状态，远程使用 Redis。后续业务对话仍由应用数据库恢复。 |
| 压缩 | 开启时阈值 12000 Token，保留最近四条消息。只影响当次推理，不改变数据库历史读取范围或长期记忆检索条件。 |

[MemoryArchiver.archive](../src/main/java/com/aftersales/care/memory/extraction/MemoryArchiver.java) 由主管对已核实设备的结案申请触发，仅归档事项类型、动作与时间。目录为 `viking://user/<user>/resources/<namespace>/<device>/`。摘要和索引由 OpenViking 服务端生成，生成滞后时应分别验证[正文与索引](OpenViking部署后账号与上下文接入指南.md)。此目录不存放本体文件。

## 5. 如何查证执行路径

- 选择本地规则，输入“申请退款和换货”，检查页面要求澄清。再输入“三号车间请帮我申请维修和退款”，核对两项草稿。确认提交前查售后列表应无新增。运行追踪应显示本地规则，不产生模型流水。
- 有授权模型时新建会话复测。在追踪页检查本轮 run 下的业务快照、实际检索、只读工具与 HarnessAgent 阶段。SSE 的 progress 表示执行阶段，result 才是最终结果。查看消费记录时按 run 关联多次 invocation。现有业务工具回调不覆盖全部 SDK 内部事件，不能仅凭没有业务工具记录断定 reviewer 未运行。
- 用户确认创建后，[CaseService.open](../src/main/java/com/aftersales/care/application/aftersales/CaseService.java) 校验企业归属、幂等请求号和同设备在途冲突。办理由 [ClaimService.act](../src/main/java/com/aftersales/care/application/complaint/ClaimService.java) 和 [ClaimTransition.decide](../src/main/java/com/aftersales/care/domain/complaint/ClaimTransition.java) 负责。到期升级、回访与外部审批对账由 [WorkflowWorker.tick](../src/main/java/com/aftersales/care/workflow/execution/WorkflowWorker.java) 定时处理。它们不依赖模型保持在线。

## 6. AgentScope Java 2.0.4 的生产装配取舍

`AgentEngine.answer` 每次准备临时目录和本轮快照，构建并关闭一个主 Harness。`ModelResolver.resolve` 按 call 和 flux 分别懒加载并复用系统模型客户端。个人模型逐轮鉴权和构建。两种方式每次都创建一个绑定 `owner/run/profile/ref` 的计量包装。一次问答内的多次推理复用这个模型，每次推理分别立账。规则模式跳过这两个入口。复核子助手仅在模型委派时运行。

官方 SDK 允许共享固定配置的 Agent，调用时用 `RuntimeContext` 指定用户和会话。官方 README 也展示了按请求构建并关闭的写法。开源 DataAgent 在启动时装配并向网关注册多个 Harness，也支持传入同一个 `Model`。官方 Managed Agents 架构按 Agent 版本、环境和挂载配置命中缓存，未命中再构建。这里引用的是公开实现和架构说明。 [2.0.4 Context](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/docs/v2/en/docs/building-blocks/context.md) · [官方 README](https://github.com/agentscope-ai/agentscope-java#hello-agentscope) · [开源 DataAgent 启动源码](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/agentscope-examples/agents/agentscope-dataagent/src/main/java/io/agentscope/dataagent/runtime/DataAgentBootstrap.java#L533-L579) · [Managed Agents 架构](https://github.com/agentscope-ai/agentscope-java/blob/main/docs/v2/en/blogs/managed-agents-agentscope-rumtime.md)

本项目的工具捕获本轮授权事实和进度回调，计量包装也绑定本轮身份。现阶段按轮构建可保持隔离。2.0.4 的 DashScope 和 OpenAI 模型在当前 Builder 用法下已经共享 `HttpTransportFactory.getDefault()`。系统客户端的参数、模型名和凭据随部署固定，修改后重启。应在目标环境量化临时 I/O、峰值并发和调用延迟。计量包装继续每轮创建。个人模型逐次授权，凭据轮换、停用和端点变化必须及时生效。复用 Harness 需要先把事实、监听器和计量改为请求级绑定，并验证跨企业并发和发布版本切换。

每次请求模型时，`app.agent.max-tokens` 默认给出 4096 Token 的输出上限，可用 `APP_AGENT_MAX_TOKENS` 覆盖。这个值不限制本轮的总用量。模型调用工具后再次生成时，会重新计算输入和输出。百炼 DeepSeek V4 兼容端点的系统模型默认发送 `enable_thinking=true`，可用 `APP_AGENT_DASHSCOPE_THINKING=false` 关闭。其他模型不使用这个新增开关。详见[百炼 DeepSeek 接口说明](https://help.aliyun.com/zh/model-studio/deepseek-api)。

供应商报告 `finish_reason=length` 时，`MeteredModel` 等待后续用量包并将该次调用记为失败。对话服务不会把被截断的答案保存为成功历史。流式预览在最终 result 之前均为临时内容。供应商不返回结束原因时无法靠这项检查识别截断。详见[前端联调记录](DeepSeek真实模型前端联调记录.md)。

系统模型沿用 `APP_AGENT_MODEL_NAME`、`APP_AGENT_BASE_URL` 和 `DASHSCOPE_API_KEY` 三项部署配置。`app.agent.protocol` 默认 auto。以 `/v1` 结尾的地址使用 OpenAI 兼容接口，其中 `/api/v1` 作为 DashScope 原生路径特例会先去除该后缀，其他地址默认使用 DashScope。特殊网关可以显式设置 openai 或 dashscope。`remote` 通过 Spring 注入单例 `DistributedStore`，缺少该依赖时远程配置启动失败。本地构造独立的 InMemoryAgentStateStore。AgentEngine 只注入当前环境的 HarnessStorage。

| SDK 开关 | 关闭的能力与本项目取舍 |
| --- | --- |
| `disableDynamicSkills`、`disableDefaultWorkspaceSkills` | 禁止每轮从工作区发现技能及合并默认工作区技能。显式注册的版本技能仓库仍可加载，适合发布时固定技能版本。 |
| `disableDynamicSubagents` | 禁止从工作区加载子助手定义。售后仍注册静态退款复核子助手，保留委派能力。 |
| `disableWorkspaceContext` | 跳过 SDK 的工作区 Markdown 提示词注入。当前使用版本中的 Prompt 和服务端组装的上下文。 |
| `disableMemoryHooks`、`disableMemoryTools` | 关闭 SDK 自动沉淀及记忆查询工具。应用的会话记录与 OpenViking 检索走独立路径。 |
| `disableTranscript` | 关闭 SDK 原始消息转录。应用有问答、执行步骤和用量流水，覆盖范围与 SDK 原始消息、工具和子助手事件有差异。需要详细审计时应按字段选择、脱敏并设定留存期。 |
| `disableSessionPersistence` | 2.0.4 标注为 no-op，本项目已移除无效调用。本地显式配置内存状态，避免 SDK 默认写出 JSON。旧目录不会自动清理。远程需核对 Redis 键空间的内容、权限、留存与清理策略，尤其是每轮使用新 `run` 的情况。 |
| `disableShellTool`、`disableWebTools`、`disableFilesystemTools`、`disableAtPathExpansion` | 禁止内置执行命令、公共网页搜索与抓取、工作区文件工具及消息内 `@路径` 展开。应用授权附件和检索继续由业务服务处理，适合现有只读售后问答。 |
| `disableToolResultEviction` | 大工具结果保留在模型上下文。SDK 默认卸载到工作区并返回占位指针，当前工具白名单没有通用文件回读能力。上线验收应验证业务工具聚合或截断预算及大输入超时，按需启用可授权回读的卸载方案。 |

按业务能力逐项配置。当前售后和运营问答依赖应用会话、只读业务工具、受控检索和已发布技能。需要跨轮恢复执行、使用文件或积累长期记忆的助手应独立评估状态、审计和沙箱。 [2.0.4 Harness 源码](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/agentscope-harness/src/main/java/io/agentscope/harness/agent/HarnessAgent.java) · [2.0.4 生产部署指南](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/docs/v2/en/docs/others/going-to-production.md)

## 7. 业务 Skill 编写检查

附件可借鉴的格式是短 YAML 元数据、何时使用、所需证据、默认步骤、缺失处理、输出和复核。售后的 `intake` 与运营的 `portfolio` 已有和目录一致的 `name`、`description`、清楚的流程及禁止推断的条件。两份技能与 `service_snapshot`、`portfolio_counts` 的实际调用边界基本一致。自定义助手由应用将管理员填写的正文包为 `guide`，工具由版本配置及代码授权。 [Agent Skills 规范](https://agentskills.io/specification) · [AgentScope 2.0.4 Skill 指南](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/docs/v2/en/docs/harness/skill.md)

写下一版时可把使用条件同时写入 `description`，把正常、数据缺失和转人工三种输出写清楚，并配上可检查的业务样例。`intake` 可用“退款已批准，到账凭证缺失”测试是否如实报告进度。`portfolio` 可用“上期为零”测试是否只报新增数量。跨企业数据、真实模型按预期加载技能和工具、长输入、模型超时及无凭证回答需单独验收。内置技能变更随新发布版本入库，已有版本依旧从自己的发布记录加载。
