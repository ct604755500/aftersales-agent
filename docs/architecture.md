# 能力与实现

[按一次对话查看编排、断点及本体维护](agent-orchestration.md) · [意图词表](../src/main/resources/ontology.ttl) · [业务关系](../src/main/resources/ontology/business.ttl) · [履约和模型版本补充](delivery.md)

## 1. 单体边界

```mermaid
flowchart LR
 U[静态工作台] --> G[SessionFilter 会话和追踪]
 G --> C[售后 REST]
 G --> R[对话 REST]
 G --> P[配置与监控 REST]
 C --> B[CaseService 与 ClaimService]
 B --> D[(H2 或 PostgreSQL)]
 D --> W[定时扫描]
 W --> X[外部审批适配器]
 R --> O[ConversationService] --> A[AgentScope]
 A --> M[ModelResolver 与 MeteredModel]
 M --> L[模型供应商]
 P --> D
```

数据库是业务事实源。客户按服务端账号归属企业查询，服务及主管处理跨客户售后。模型凭据、会话与消费记录按账号隔离。单进程只支持一份任务调度和会话认证。Redis 只用于远程工作区，不要求本地安装。基础框架采用 [Spring Boot Servlet 静态资源](https://docs.spring.io/spring-boot/3.5/reference/web/servlet.html)。页面无需单独构建。

## 2. 业务状态和问责

```mermaid
flowchart TD
 E[问题描述] --> S[售后事件]
 S -->|可后补| O[订单与只读设备线索]
 S --> A[维修或投诉]
 S --> B[退款或换货或费用复核]
 A --> C[受理与处理]
 C -->|维修可派工| F[办结待确认]
 A -->|升级| D[主管或外部审批]
 B -->|受理后送审| D
 D -->|投诉批准| C
 D -->|拒绝| Z[已拒绝]
 D -->|退款批准| P[待付款核对]
 P -->|主管登记凭证| F
 D -->|换货或复核批准| H[待执行]
 H -->|办结| F
 F -->|客户确认| I[已完成]
 F -->|维修或投诉重开| A
 I --> J[回访任务]
```

同一 service_case 下的 claim 分开更新。补核订单由 EvidenceService 同时校验所有关联事项，原始申请线索保存在 submitted_device 供重放校验。申请幂等键由账号和 requestId 组成，设备锁用于检查同类在途事项，命令需匹配 revision。撤回适用于待受理、处理中。补充、催办仅写时间线并推进版本，催办间隔一小时。退款与换货互斥。派工记录工程师和预约时间，尚无排班系统。售后截止时间是连续小时制。费用审批不触发真实支付。

## 3. 本体与对话

```mermaid
flowchart LR
 Q[用户输入] --> I[Jena 读取 RDF 与 SKOS]
 I --> D[分句识别意图与否定]
 D --> E[当前账号设备消歧]
 E --> F[授权业务快照]
 F --> L[本地规则]
 F --> H[HarnessAgent]
 L --> T[建议草稿]
 H --> T
 T --> U[页面核对与提交]
 U --> V[再次鉴权和状态校验]
```

ontology.ttl 保存标准类别和别名。IntentVocabulary 通过 Jena 加载申请类型、互斥关系和政策依赖。IntentAnalyzer 分句提取复合诉求，IntentRules 排除否定、查询、撤销和条件式咨询。出现互斥草稿先请求澄清，提交时 ServicePolicy 再次校验。只从明确诉求生成候选草稿。涉及多台设备时分开办理。规则覆盖范围见 evaluation.tsv，尚未实现 OWL 复杂推理。服务端重新查询业务状态，模型答复没有业务写入权限。

业务本体以 business.ttl 为基础。客服和管理员编辑关系与状态，技术岗独立审核。OntologyService 合并批准项，TaskPlanner 在一次规划中使用同一个发布号。关联字段属于说明性数据，不能改变仓储查询和访问控制。[维护入口与回退](ontology-mapping.md#生产环境里如何变更)

## 4. Agent、Prompt、Skill、Tool

```mermaid
flowchart TD
 V[agent_release 不可变版本] --> P[系统 Prompt]
 V --> S[只读 Skill]
 P --> H[每次独立创建 HarnessAgent]
 S --> H
 H --> A[工具白名单及 PermissionContext]
 A --> T[只读快照或聚合统计]
 A --> R[可选 reviewer 子 Agent]
 R --> W[隔离工作区]
 H --> M[按用户选择模型]
```

| 所属 Agent | Prompt | Skill | 工具与权限 |
| --- | --- | --- | --- |
| care | agents/care/prompt.md 约束服务承诺、证据及分项答复 | intake 分流、在途核对、退款材料与确认 | service_snapshot 仅当前已选设备，agent_spawn 仅静态声明的 reviewer |
| reviewer | agents/care/reviewer.md 检查证据矛盾与缺口 | 无独立发布项 | 隔离工作区，声明空工具清单，最多两轮，由主模型决定是否委派 |
| insights | agents/insights/prompt.md 要求区分统计事实与假设 | portfolio 按类别状态汇总，缺少上期数据不做环比 | portfolio_counts 内部角色可用，无客户原文 |
| 管理员新增 | 保存系统指令并固定发布版本 | guide 随同一个 Agent 版本保存 | 仅专属 Skill 加载，不授予售后工具 |

内置定义在空库初始化一次，后续变更必须通过发布迁移插入更高版本，不能只修改资源后重启。自定义同 code 再发布新增版本，旧会话沿用原 release_id。没有面向用户的独立 Skill 或 Prompt 市场。共享远程能力将来可在注册受信 MCP 客户端后，按 Agent 显式授权具体工具。本次没有部署或开放通用 MCP 服务。业务工具及加载工具均通过严格白名单，禁用动态技能、动态子 Agent、Shell、Web、文件操作和路径展开。

依据 [Skill](https://java.agentscope.io/v2/zh/docs/harness/skill)、[子 Agent](https://java.agentscope.io/v2/zh/docs/harness/subagent) 和本机 2.0.4 发布包的实际接口。SDK 逐次运行隔离，运行结束关闭实例和清理本地临时工作区。

## 5. 上下文、记忆和知识

业务表和会话统一存放在 PostgreSQL 的 after_sales 数据库、care 模式。Redis DB 2 存放远程 AgentScope 工作区。外部文档和结案记忆分开管理，参阅 [WeKnora 处理流程](WeKnora售后知识库与文件处理流程.md)和 [OpenViking 账号与上下文](OpenViking部署后账号与上下文接入指南.md)。

```mermaid
flowchart LR
 DB[(conversation_turn 原文)] -->|最近六轮同设备同版本| B[上下文组装]
 K[WeKnora] -->|政策证据及文档 ID| B
 A[主管归档结案时间线] --> O[OpenViking 资源]
 O --> L0[设备目录摘要 L0]
 L0 --> F[限定目录 find]
 F --> L1[命中后读取概览 L1]
 L1 --> L2[原文 L2]
 L2 --> B
 B --> H[单次 HarnessAgent]
 H -->|远程模式| R[Redis 工作区]
```

原始问答独立保存。应用管理跨轮历史，SDK sessionId 使用独立 runId。SDK 转录与自动长期记忆关闭，ReActAgent 仍独立持久化当轮状态。[生产能力取舍](agent-orchestration.md#6-agentscope-java-204-的生产装配取舍)记录了留存核对事项。模型输入有历史长度限制。压缩设置为 12000 Token 触发，保留最近 4 条消息，作用于当次推理内的消息列表。不会把一条长提示自动切成多轮。未实测长上下文效果。参考 [AgentScope 压缩](https://java.agentscope.io/v2/zh/docs/harness/compaction)。

归档只取已完成事项类型、动作和时间。OpenViking 的目录层级生成由服务端负责，客户端主动读取，实际生成取决于服务器版本、索引和语义配置。[分层说明](https://github.com/volcengine/OpenViking/blob/main/docs/en/concepts/03-context-layers.md)与[检索文档](https://github.com/volcengine/OpenViking/blob/main/docs/en/api/06-retrieval.md)。设备 ID 全局唯一且本版无设备转让。未来转让须分离原企业记忆后再启用。检索失败记录降级，禁止由记忆认定当前退款结果。

## 6. 模型网关与成本

```mermaid
sequenceDiagram
 participant U as 页面
 participant M as ModelResolver 与 MeteredModel
 participant A as HarnessAgent
 participant L as 供应商
 U->>M: 模型 ID 和密钥 ID
 M->>M: 账号、主机、密钥状态校验
 M->>A: 受计量的官方 Model
 loop 每次推理
 A->>M: 订阅模型请求
 M->>M: 检查额度，登记 RUNNING
 M->>L: 调用模型
 L-->>M: 响应与 Usage
 M->>M: 更新状态、耗时、Token 与预估金额
 M-->>A: 结果
 end
```

个人密钥 AES-256-GCM，随机 12 字节 nonce，以账号、凭据 ID、主机绑定密文。个人配置单价不可修改，价格变化时新增配置。估价等于输入和输出分别乘以每百万 Token 单价后求和再除以一百万。缓存、思考量单独保存，不重复累加。缺失用量不填零，系统模型未定价。额度是单一模型配置累计软限制，最后一次和并发调用可能超出，不能作为财务扣费依据。

## 7. 调度和失败恢复

```mermaid
flowchart LR
 C[状态更新与任务同事务写入] --> R[READY]
 R --> L[条件更新取得租约]
 L --> Q[按业务键对账]
 Q -->|明确不存在| S[幂等创建]
 S --> P[POLL]
 Q -->|办理中| P
 P --> L
 Q -->|审批结束| D[同步申请与时间线]
 L -->|过期| R
 Q -->|失败| T[退避重试]
 T -->|五次失败| X[DEAD]
 X -->|主管重新对账| R
```

默认 30 秒扫描一次，90 秒执行租约，已知实例不会因 404 再创建。迟到响应按租约值过滤。回访任务只生成待办，不自动联系客户。SLA 触发后转主管并清除该计时点。模型中断标记失败或中断，不重放未确认的请求。

## 8. 评测与观测

```mermaid
flowchart LR
 HTTP[HTTP traceId] --> T[conversation_turn]
 T --> S[run_step]
 T --> I[invocation]
 HTTP --> E[case_event]
 T --> UI[运行追踪与成功 P95]
 I --> U[费用统计]
 TSV[意图用例] --> C[逐案比较意图与草稿]
 C --> V[evaluation 历史]
 R[模型场景] --> H[同一对话服务和计量路径]
 H --> A[AnswerChecks 词项、工具和时延]
 A --> D[model_evaluation]
```

耗时面板基于当前账号最近 150 次运行，成功样本取最近秩 P95。业务事件记录办理请求独立 traceId。日志只记录跟踪号、HTTP 方法、状态和耗时等元数据。Micrometer 记录 care.chat、care.model.calls、care.job.failure。AgentSpan 在对话和 HarnessAgent 创建 OpenTelemetry span。未连接外部 OTel Collector、Tempo、Grafana。POST /api/chat/stream 使用 SSE 推送 progress、result 或 failure。默认 flux 还会推送 reset 和 delta，前端只预览主助手的文本增量。配置 call 可关闭预览。完整 JSON 接口始终使用 call。断开连接不重新发起推理。
