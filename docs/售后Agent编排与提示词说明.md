# 售后 Agent 编排与提示词说明

适用版本为内置售后助手和运营助手 v3。项目使用 Spring Boot 单体与 AgentScope Java 2.0.4。本文按一次对话实际执行的顺序说明代码、提示词和业务流程的分工。

## 一、谁在回答客户

进入“智能助手”后，用户选择助手版本及运行模式。**选择 rules 时由 Java 直接回答，选择模型时才会把系统提示词交给 HarnessAgent。** 售后助手不会因为提问涉及统计而自动切换到运营助手。

| 助手 | 谁可以使用 | 擅长处理什么 | 提示词和技能 | 允许使用的业务工具 |
| --- | --- | --- | --- | --- |
| 智能售后助手 care | 客户及工作人员 | 按设备拆分维修、退款、投诉等诉求，核对历史和状态，指出缺少的资料 | [售后主指令](../src/main/resources/agents/care/prompt.md)、[受理技能 intake](../src/main/resources/agents/care/skills/intake/SKILL.md) | service_snapshot 返回已准备的授权快照。复杂退款可请求 reviewer |
| 退款材料复核助手 reviewer | 仅供 care 委派 | 核对记录、金额和凭证之间的矛盾，指出不宜承诺的结论 | [复核指令](../src/main/resources/agents/care/reviewer.md) | 没有业务查询工具，只能使用主助手交来的材料 |
| 售后运营分析 insights | 工作人员 | 对比投诉、超时、重复维修和回访，解释统计口径及局限 | [运营主指令](../src/main/resources/agents/insights/prompt.md)、[指标技能 portfolio](../src/main/resources/agents/insights/skills/portfolio/SKILL.md) | portfolio_counts 返回本轮汇总数据 |
| 自定义助手 | 按版本权限，草稿限管理员 | 执行管理员为该版本编写的任务 | agent_release.prompt 与该版本的 guide 技能 | 绑定知识源并开启知识工具后可用 knowledge_lookup，不自动继承售后工具 |

## 二、从一条消息到一份答复

```mermaid
flowchart TD
    U[用户选择助手版本并提问] --> API[ConversationController]
    API --> S[ConversationService 核对身份、模型策略与会话]
    S --> B{所选助手}
    B -->|care| C[ContextAssembler 准备授权设备和历史]
    C --> P[TaskPlanner 拆分任务并核对状态]
    V[意图词表与业务本体] --> P
    P --> F[组装设备与申请快照]
    B -->|insights| I[PortfolioService 汇总授权统计]
    F --> D{运行模式}
    I --> D
    D -->|rules| R[直接返回快照及规则答复]
    D -->|模型| H[按条件读取近期对话、政策和长期记忆]
    B -->|自定义助手| K[按版本检索获准知识]
    H --> A[AgentEngine 组装本轮 HarnessAgent]
    K --> A
    A --> M[模型生成回答或请求工具]
    M -->|读取技能或授权快照| T[工具权限检查]
    T --> M
    M -->|售后助手可选| X[reviewer 复核已提供的证据]
    X --> M
    M -->|最终答复| O[记录回答、耗时与运行编号]
    R --> O
    O --> UI[页面展示回答和售后任务卡]
    UI -->|用户另外确认办理| W[业务服务重新检查权限和状态]
```

1. **接收问题。** [ConversationController](../src/main/java/com/aftersales/care/api/conversation/ConversationController.java) 提供 POST /api/chat 和 /api/chat/stream。网页使用 SSE。默认 flux 流式推送阶段进度和主助手正文增量，新一轮模型调用清空旧预览，最后用完整结果替换。切换 call 时仅有进度和最终答复。阶段提示不代表模型已经输出首个字。
2. **选择版本。** [ConversationService](../src/main/java/com/aftersales/care/application/conversation/ConversationService.java) 通过 [AgentCatalog](../src/main/java/com/aftersales/care/application/catalog/AgentCatalog.java) 加载指定发布版本。服务端检查身份、草稿访问、固定模型策略、个人模型使用限制和同一会话的版本一致性。
3. **确定客户在说什么。** [ContextAssembler](../src/main/java/com/aftersales/care/application/conversation/ContextAssembler.java) 读取用户有权查看的设备。[TaskPlanner](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java) 结合 [客户用语](../src/main/resources/ontology.ttl)、[业务本体](../src/main/resources/ontology/business.ttl)、分句规则和现有申请，生成业务对象、建议动作、所需资料和任务状态。界面上的任务卡来自这一步。
4. **准备证据。** 售后分支由 Java 预取快照和任务清单，运营分支由 [PortfolioService](../src/main/java/com/aftersales/care/application/quality/PortfolioService.java) 准备统计数据。模型只能通过本轮工具读取已经准备好的业务快照，重复调用不会重新查询数据库。
5. **组装模型请求。** [ModelResolver](../src/main/java/com/aftersales/care/agent/harness/ModelResolver.java) 选择模型与凭据。[AgentEngine](../src/main/java/com/aftersales/care/agent/harness/AgentEngine.java) 创建工作区和 HarnessAgent，把系统指令、技能仓库、允许的工具和子助手注册到本轮实例。客户原话、历史与检索资料放在用户消息中，售后分支还附带任务计划。知识库资料标明由系统检索，投诉任务将提交条件与超时核查分开。单次生成默认最多 4096 Token，包含当前 DeepSeek 的推理用量。供应商报长度截断时保留用量并结束失败，不将片段保存为完整回答。参见[真实场景联调](DeepSeek真实模型前端联调记录.md)。
6. **执行与记录。** [MeteredModel](../src/main/java/com/aftersales/care/agent/hook/MeteredModel.java) 记录模型请求、用量和费用。主助手最多迭代六轮，外层最多等待 110 秒。异常时记录失败信息，释放并发名额。一次问答可以对应多次模型调用。
7. **用户确认后办理。** 模型回答不会触发付款、派工或审批。用户另行提交表单，由 [CaseService](../src/main/java/com/aftersales/care/application/aftersales/CaseService.java) 创建申请，或由 [ClaimService](../src/main/java/com/aftersales/care/application/complaint/ClaimService.java) 核对当前版本并办理。到期提醒、回访、外部审批轮询由 [WorkflowWorker](../src/main/java/com/aftersales/care/workflow/execution/WorkflowWorker.java) 定时执行。

## 三、一次退款咨询如何分工

假设客户选中一台设备后说“修了三次还不好，想退款，先别撤回原投诉”。以下是预期处理方式，具体资料以本次授权查询结果为准。

```mermaid
sequenceDiagram
    participant U as 客户
    participant J as Java 应用
    participant A as 售后主助手
    participant T as 授权快照工具
    participant R as 退款复核助手
    U->>J: 提出退款，要求保留投诉
    J->>J: 匹配设备、历史记录和禁止撤回约束
    J->>A: 系统指令、客户问题、任务计划与适用的参考资料
    A->>T: service_snapshot
    T-->>A: 本轮已有的维修、申请及合同信息
    opt 证据矛盾或材料复杂且模型决定委派
        A->>R: 仅转交有关的脱敏事实和待核实问题
        R-->>A: 已核实、待核对、不宜承诺、下一步
    end
    A-->>J: 说明已知记录和缺少的材料
    J-->>U: 展示答复与可核对的任务
    opt 用户确认提交
        U->>J: 提交退款申请
        J->>J: 校验企业、设备、冲突和防重编号
        J-->>U: 返回实际受理结果
    end
```

- 如果只能核实两次维修，主助手应询问第三次维修的工单或日期。三次维修也不足以证明符合退款条件。
- reviewer 最多两轮，使用隔离工作区。它不能补查客户或拆阅附件。是否委派取决于模型。主助手提交脱敏材料属于提示词要求，不能据此认定存在独立的字段级脱敏检查。
- 用户说不撤回投诉时，不能建议撤销或另建投诉。若页面任务与原话冲突，应暂停确认并核对原单。模型文案不会改写 Java 已生成的任务卡。
- 正式退款还要经过材料检查、审批和财务核验。批准不等于到账。缺少执行记录时，回答只能说明已知审批状态。

## 四、Prompt、Skill、权限如何一起生效

| 组成 | 解决的问题 | 生效位置 |
| --- | --- | --- |
| 系统 Prompt | 由谁回答、需要遵守什么边界、如何处理矛盾和组织回答 | [AgentPrompts.system](../src/main/java/com/aftersales/care/agent/prompt/AgentPrompts.java) 在版本指令后追加技能名和只读约束 |
| Skill | 这类业务按什么顺序核实资料、使用什么统计口径 | [SkillBundle.install](../src/main/java/com/aftersales/care/agent/skill/SkillBundle.java) 将技能写入本轮 bundle 目录。SDK 提供 load_skill_through_path，是否实际加载由模型决定 |
| Tool 与 Permission | 允许读什么、调用范围有多大 | [AgentPermissions](../src/main/java/com/aftersales/care/agent/permission/AgentPermissions.java) 配置严格允许列表。关闭 Shell、通用网页访问、任意文件工具和动态子助手 |
| 子助手 | 是否需要第二份证据核对意见 | [EvidenceReviewer](../src/main/java/com/aftersales/care/agent/subagent/EvidenceReviewer.java) 仅由售后分支注册，主模型可通过 agent_spawn 委派 |
| 服务端业务规则 | 能否提交、撤回、升级或登记到账 | 应用服务、状态机、事务与审计。不能通过更改提示词绕过 |

### 这三份提示词的写作依据

[OpenAI 提示词工程指南](https://developers.openai.com/api/docs/guides/prompt-engineering) 建议分清身份、指令、示例和上下文。[Google 提示词设计指南](https://ai.google.dev/gemini-api/docs/prompting-strategies) 建议明确任务、约束、输入和输出，并用结构和示例减少歧义。项目据此约定六项检查，具体章节名称可随角色调整。

1. 角色与目标明确到服务对象和预期结果。
2. 技能与工具只列本版本真正注册的能力。
3. 上下文和核对步骤区分客户陈述、业务记录、政策与历史记忆。
4. 权限和异常说明查不到、资料冲突或用户要求越权时如何回答。
5. 输出格式适合接收者，客户得到下一步，复核助手返回核查意见，运营人员得到口径与建议。
6. 示例包含容易答错的反例。示例数据不能用于回答真实问题。

## 五、上下文、长期记忆和工作区

| 来源 | 实际读取条件 | 注意事项 |
| --- | --- | --- |
| 业务会话 | 按账号及会话取最近六轮成功问答。保留上下文时按设备过滤，历史答复每条最多取 600 字符 | 切换版本应新建会话，不保证跨会话恢复未提交草稿 |
| WeKnora | 售后模型分支在政策检索已启用且命中政策类诉求时，按词表中的固定问题逐类检索。自定义知识助手按版本配置检索 | 只引用实际获得的资料编号。没有检索结果时不能补造条款 |
| OpenViking | 售后模型分支已启用长期记忆、已选定设备且意图不只是进度时读取 L0，命中合规文件后再取 L1 和 L2 | [结案归档](../src/main/java/com/aftersales/care/memory/extraction/MemoryArchiver.java) 由主管触发，材料限事项类型、操作和时间。[归档正文和语义索引分开核验](OpenViking部署后账号与上下文接入指南.md) |
| 本地与 Redis 工作区 | 每次运行分配临时工作区，remote 模式使用 Redis 分布式存储。SDK 会话编号取本轮 run | 关闭工作区自动注入、SDK 转录与内置记忆工具。应用准备跨轮历史，SDK 本地每轮使用独立内存状态，远程按部署配置保存到 Redis |
| 上下文压缩 | 版本启用且全局允许时，阈值 12,000 Token，保留最近四条消息 | 影响本轮推理，不改变数据库历史、归档规则或 OpenViking 检索条件 |

## 六、版本升级与验证

- **新库**首次启动只安装 care v3 与 insights v3。**已有 v1 或 v2 的库**在运行新包时追加 v3，沿用原模型策略、知识范围、上下文设置与草稿标记，不覆盖旧记录。重复启动不会新增相同版本。v1 会话继续引用原主指令和技能，复核指令来自 [v1 存档](../src/main/resources/agents/care/history/v1/reviewer.md)。
- 后续修改内置指令需同步提升 AgentCatalog.BUILTIN_REVISION，保存历史 reviewer 并更新版本映射。仅替换同版本 Markdown 不会刷新数据库中的主 Prompt。发布前核对 prompt、skill 各自不超过 3,000 字符。
- 运行项目根目录下的 `./tools/verify.ps1 -Offline`。[PromptReleaseTest](../src/test/java/com/aftersales/care/PromptReleaseTest.java) 验证旧库升级、重启防重、复核权限，以及由真实 HarnessAgent 发给本地测试模型的两份系统消息。模型返回固定文本，不能由此推断真实模型准确率。
- 打开“智能助手”，新建会话，选择对应 v3 和已授权模型。用售后角色测试“退款批准后是不是已经到账”，用内部账号测试“上个月没有维修样本，重复维修率下降了吗”。分别核对回答、运行追踪中的只读工具和消费记录。规则模式可用来对照业务计划，不用于验证提示词。
- 回退时，保留旧版本的环境可新建会话选择原有版本。空库只有 v3，不会自动生成 v1。不要覆盖历史发布行。涉及应用包回退时需同时核对类路径上的复核指令和数据库版本。

更多资料见 [业务对象及表结构](ontology-mapping.md)、[环境与配置](integration.md)、[尚未解决的业务缺口](implementation-review-20261217.md)。
