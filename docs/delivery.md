# 需求追踪与交付

原方案与后续范围见 [差距基线](plan-gap-audit.md)。原始验收话术见 [回放集](plan-replay.tsv)。本次按以下要求验证，证据附后。

| 编号 | 目标与验收反例 |
| --- | --- |
| ONT-01 | 九类语义、授权事实、状态、规则和能力。别名冲突及无对应能力的路由不得静默启用 |
| INT-01 | 十场景与否定约束，过往报修不能成为新报修，多任务部分失败不丢结果 |
| DATA-01 | 图中二十个对象的事实关系，跨企业不可见，不能借外部标识串单 |
| WF01–03 | 提交、防重、分流和投诉升级。模型不能提交，旧版本不能覆盖 |
| WF04–07 | 超时、重复服务、材料预审和通知。缺件不应送审，失败可恢复 |
| WF08–10 | 回访、知识、统计。区分复发和新问题，展示样本量与无样本 |
| PLAT-01 | 按助手配置可复用的知识问答，资源权限不由提示文本决定 |
| BILL-01 | 凭据授权、成本计量、预算，未知用量不能视作免费 |
| OBS-01 | 追踪、评测、重试、故障演练和运行监控 |
| CFG-01 | [application.yml 的 remote 配置](integration.md)。兼容现有私有文件，也可只使用环境变量 | RemoteConfigTest 覆盖本地隔离、四项服务默认参数、环境变量和文件覆盖。已离线读取本机原配置，尚未验证远程网络、认证、存储和召回 |
| DEV-01 | 开发技能、测试隔离、自动检查、契约和交付证据 |


## V11 对照验收 · 2026-12-16

基线记录的是 V5。验收入口见 [逐步操作](acceptance.md)、[自动化结果](verification.md)、[PlanReplayTest](../src/test/java/com/lanhao/care/PlanReplayTest.java) 和 [浏览器流程](../tools/browser.cjs)。以下按原文编号列举。已验证指本地环境的指定行为，所有样例均为合成数据。

| 章节与编号 | 实现路径与验证证据 | 状态及边界 |
| --- | --- | --- |
| 1 DATA-01 | V6–V10、ScenarioData、JdbcFulfilmentStore，GET /api/claims/{id}/evidence。8096 实查 2 企业、6 设备、10 申请 | 本地对象与关联已验证。待接真实客户授权关系、订单与维修源系统。联系人授权用有效标志，未同步到期时间 |
| 2 INT-01 | TaskPlanner、ContextAssembler、conversation_plan 及对话任务卡。14 轮话术经 /api/chat 回放和服务层断言 | 原文规则回归已验证。历史指代基于最近对话与唯一候选，复杂转折、长跨度指代仍需扩展标注集 |
| 3 ONT-01 | ontology.ttl 与 ontology/business.ttl 均由 Jena 加载。服务运营查看 /api/agents/ontology | 已验证加载、状态和任务路由。没有在线编辑或按助手独立热切换 |
| 3 ONT-02 | [方案 A 至 T 与实际表结构](ontology-mapping.md)。9 个领域、68 个业务类、58 个关系、13 类核查资料。区分费用复核和费用投诉 | BusinessOntologyTest、BusinessSchemaTest、PlanReplayTest 和浏览器验证通过。隔离 H2 核对 28 张表的 159 个不同字段。未验证外部生产库或真实财务结果 |
| 4 WF01 | CaseService + intake_snapshot。按账号和请求号防重，提交前不建单，补核保留原始输入，旧会话可打开任务 | 已验证重放、改约参数冲突、并发和企业隔离。未保存用户未提交的半填表单 |
| 4 WF02 | 业务归组、工程师区域与能力、在途工单负载、待调度和变更协调。浏览器验证受理、派工 | 部分实现。未接真实人员排班、工程师移动接单、定位签到 |
| 4 WF03 | 投诉分类、历史次数与停产影响定优、关联原单、升级留痕、人工决定 | 同设备在途拦截已验证。跨表述相似度合并仍需人工，未以语义分数自动并单 |
| 4 WF04 | ServiceDeadlines、ResponsePolicy、JdbcJobRepository.warn、WorkflowWorker。接单、联系、临期和超时分别去重，重复催办生成关注任务 | 已验证合同优先、暂停恢复、周末及假期顺延、旧策略冲突。当前按上海整日历，未含半天班次或调休补班 |
| 4 WF05 | 维修记录、收费与报价、回访分类、重开保留原工单。LH-001 三次维修和两次投诉 | 已验证历史归集。是否同故障复发仍需人工认定，不能从次数直接推断退款资格 |
| 4 WF06 | EvidenceService、RefundService、RefundReview。浏览器跑通材料上传、送审、售后/技术/商务/财务、登记到账、客户确认 | 本地已验证。外部审批 LhApprovalGateway 按业务键查询与轮询，真实模板、支付结果对账待联调。无支付指令 |
| 4 WF07 | service_notice、办理动态、详情，变更与通知在同事务提交，SLA 消息按时点去重 | 站内记录已实现。未发送短信、邮件或企业消息，缺外部送达回执、发送重试 |
| 4 WF08 | 客户确认后按规则排 FOLLOW_UP，回访评分、分类、新问题与重开 | 有待办和人工登记，未做自动外呼、自动新建关联单 |
| 4 WF09 | 结案待审、重开撤销待审、脱敏归档。内部知识由主管录入和撤回 | 内部检索和撤回已验证。结案自动提炼后审核发布至远端索引、远端撤回未闭环 |
| 4 WF10 | QualityReports、PortfolioService，按日保存含上周、自然月、30 天对照的快照 | 统计已验证。归因展示分类和当前处理人，未推断责任部门，未对外推送周报 |
| 5–6 | Spring Boot 单体，内置页面，接口、应用、领域和基础设施分离。LayeringTest | 按后续决定取消三工程整合、设备 CRUD 和独立用户资源市场 |
| PROMPT-02 | [三份提示词、两份技能和编排说明](售后Agent编排与提示词说明.md) | PromptReleaseTest 已在隔离库验证版本升级、旧版保留及主助手系统消息。复核助手已验证指令与权限声明，真实模型委派和回答质量待验证 |
| 7 PLAT-01 | AgentCatalog、KnowledgeService、KnowledgeTool、AgentPermissions。ConnectorTest.knowledgeReleaseContract 使用本地协议替身和真实 SDK | 配置第二类助手、调试、发布与撤回知识已验证。内部检索使用二元词组，最多 200 条候选取前三。WeKnora 使用部署指定库，未做用户任意库授权 |
| 8 | ModelService、ModelResolver 和 MeteredModel 复核所有者、主机、授权模型、有效期、额度。remote 默认限制业务数据使用个人模型 | 已验证模拟供应商。支持个人、平台、固定系统模型。未支持多个受管固定模型池或按助手逐供应商授权 |
| 9 BILL-01 | 消费记录、/api/billing 和 /api/billing/overview。价格快照、会话、版本、预算提示、部门和用户排行、财务单笔对账 | 本地已验证。人民币单币种、个人软额度，不含供应商账单自动导入、组织硬额度和跨币种结算 |
| 10 | 按 Agent 绑定 Prompt、专属 Skill、知识工具和上下文策略。V11 新增 release_review。新草稿须独立调试、同版本最新评测通过、送审、技术岗复核才能发布 | 本地替身验证调试、工具命中、分岗审核和驳回隔离。保留既有版本。尚无多技能自由组合和全资源一键回滚 |
| 11 | 工作概览、智能助手、售后服务、办理动态、服务运营、工作流、Agent 管理、模型与密钥、消费记录、运行追踪、评测中心 | 按单体收拢菜单，未逐页交付完整组织管理和通用编排设计器 |
| 12–13 OBS-01 | 规则集、模型评测、运行追踪、推理计量、租约与失败恢复、端到端浏览器测试 | 未验真实模型与子 Agent 触发率、外部监控采集、分布式并发恢复或生产压测。单实例中断恢复不能直接用于多活 |
| CFG-01 | [application.yml 的 remote 配置](integration.md)。兼容现有私有文件，也可只使用环境变量 | RemoteConfigTest 覆盖本地隔离、四项服务默认参数、环境变量和文件覆盖。已离线读取本机原配置，尚未验证远程网络、认证、存储和召回 |
| DEV-01 | AGENTS.md、agent.md、9 个开发技能、治理测试、CI 及缺陷演练。见 [工程规范](engineering.md) | 本地通过。仓库托管、分支保护、发布审批、CI 专用 PostgreSQL 尚未在远端执行 |

## 业务对象与写入边界

| 对象 | 落库及核对路径 |
| --- | --- |
| A–E 企业、联系人、销售单、明细、设备 | customer_account → customer_contact，sales_order → sales_item → equipment。设备只读，销售行须同时核对单号和企业 |
| F–J 售后、维修、退款、换货、投诉 | service_case → claim，服务安排在 service_profile，首提交在 intake_snapshot，退换在 return_request，投诉在 complaint_detail |
| K–M 工单、工程师、维修记录 | repair_order → field_engineer、repair_result。未完工时没有真实维修结论 |
| N–O 投诉处理和升级 | complaint_action 按动作和升级层级记录，case_event 追踪通用事件 |
| P–Q 退款审批和执行 | refund_decision 每阶段一条，refund_transfer 以申请和财务流水分别限制重复 |
| R–T 回访、附件、时间线 | followup_result、service_attachment、case_event。附件不发给模型，模型只读预约与业务摘要中授权的事实 |

## 处理链路

```mermaid
flowchart TD
    A[用户及企业身份] --> B[助手版本与模型策略]
    B --> C[分句与指代]
    D[意图词表与业务本体] --> C
    C --> E[授权设备、订单、维修与投诉事实]
    E --> F[多任务计划及禁止动作]
    F --> G[本地规则或 HarnessAgent]
    H[授权知识、历史、只读工具及复核子任务] --> G
    G --> I[对话卡片和追踪]
    I --> J[用户核对后明确提交]
    J --> K[权限、请求号、状态与版本复核]
    K --> L[独立子申请与审计事务]
    L --> M[工单和 SLA 调度]
    L --> N[材料预审与分岗审批或外部对账]
    N --> O[财务登记后客户确认]
    O --> P[回访和知识待审]
    G --> Q[每次模型请求的用量、版本评测、预算与对账]
```
