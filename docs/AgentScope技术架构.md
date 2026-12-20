# AgentScope 技术架构与面试问答

这份说明面向接手售后工作台的开发者。面试时先讲清一次请求如何处理，再挑一项真的出过问题的设计说明复现过程、取舍和验证结果。项目使用 Java 21、Spring Boot 3.5.16 和 AgentScope Java 2.0.4。

## 一分钟介绍

> 客户说“三号车间请帮我申请维修和退款”，系统先按登录身份查他能看的设备，把维修和退款拆成两项诉求。规则引擎核对冲突、设备和可建议的动作。选择模型时，应用再查已授权的业务数据、相关政策和同设备结案记忆，让模型解释依据和待补信息。页面能实时预览主助手的文字。客户确认后，单独的业务接口重新检查权限、版本和重复请求，才会写入申请。审批、到账、回访分别有自己的业务状态。我们能从一次运行追溯到多次模型调用、工具使用和费用记录。

## 架构与技术项

```mermaid
flowchart TD
  UI[浏览器] --> API[会话身份与对话接口]
  API --> C[ConversationService]
  C --> P[意图词表与已发布本体]
  P --> F[企业授权与业务快照]
  F --> R{所选模式}
  R -->|规则| G[确定性答复]
  R -->|模型| E[历史、政策和设备结案记忆]
  W[(WeKnora)] --> E
  V[(OpenViking)] --> E
  E --> H[HarnessAgent]
  H --> T[版本技能、白名单工具、可选复核助手]
  T --> H
  H --> M[MeteredModel 与供应商模型]
  M --> H
  H -->|主助手增量| S[SSE 预览]
  H --> D[最终答复与运行记录]
  G --> D
  D --> UI
  S --> UI
  UI -->|另行确认| A[建单、审批和到账接口]
  A --> B[业务鉴权、状态、版本、防重和审计]
  B --> PG[(after_sales)]
  D --> PG
```

| 技术 | 在项目中的具体作用 | 阅读入口 |
| --- | --- | --- |
| HarnessAgent、RuntimeContext、UserMessage | 按发布版本装配，传服务端用户和本轮运行编号 | [AgentEngine](../src/main/java/com/aftersales/care/agent/harness/AgentEngine.java) |
| Toolkit、权限规则、静态子助手 | 控制模型能读取的已授权事实，限制委派范围 | [AgentPermissions](../src/main/java/com/aftersales/care/agent/permission/AgentPermissions.java)、[EvidenceReviewer](../src/main/java/com/aftersales/care/agent/subagent/EvidenceReviewer.java) |
| Skill 仓库、系统指令 | 将同一发布版本的 Markdown 放入独立临时目录，供模型显式读取 | [SkillBundle](../src/main/java/com/aftersales/care/agent/skill/SkillBundle.java)、[AgentPrompts](../src/main/java/com/aftersales/care/agent/prompt/AgentPrompts.java) |
| Model、GenerateOptions、ExecutionConfig | 适配 OpenAI 兼容服务和 DashScope，按部署配置限制输出和尝试次数 | [ModelResolver](../src/main/java/com/aftersales/care/agent/harness/ModelResolver.java) |
| Reactor Flux、AgentEvent、SseEmitter | 过滤并转发主助手正文，控制终态和网页展示 | [ChatStream](../src/main/java/com/aftersales/care/api/conversation/ChatStream.java)、[页面](../src/main/resources/static/care.js) |
| 模型包装、Token 用量、跟踪 | 一轮对话按多次实际推理立账，汇总输入、输出、推理和缓存用量 | [MeteredModel](../src/main/java/com/aftersales/care/agent/hook/MeteredModel.java) |
| 上下文压缩、隔离状态、Redis 工作区 | 控制本轮模型上下文与 SDK 工作区，业务历史由应用恢复 | [架构与存储](architecture.md) |
| Jena、PostgreSQL、WeKnora、OpenViking | 作为应用侧业务能力，分别提供本体解释、业务事实、参考资料和长期记忆 | [本体](ontology-mapping.md)、[检索器](../src/main/java/com/aftersales/care/memory/retrieval/EvidenceRetriever.java) |

对照锁定版本的 [HarnessAgent 源码](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/agentscope-harness/src/main/java/io/agentscope/harness/agent/HarnessAgent.java)、[运行上下文](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/docs/v2/en/docs/building-blocks/context.md)、[Skill 文档](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/docs/v2/en/docs/harness/skill.md)和[官方 DataAgent 装配示例](https://github.com/agentscope-ai/agentscope-java/blob/v2.0.4/agentscope-examples/agents/agentscope-dataagent/src/main/java/io/agentscope/dataagent/runtime/DataAgentBootstrap.java)。公开示例能证明一种用法可行，实际并发和费用需要单独测量。

## 高频追问与回答

### 1. 为什么每轮构建 HarnessAgent？每次调用大模型都 build 吗？

一次售后提问会捕获本轮已授权的快照、工具回调、版本技能和计量信息。按轮构建并在结束时关闭能隔离这些状态。同一轮可能先让模型选工具，再带着结果继续推理，这两次推理复用该轮实例。规则模式不构建 Harness。官方也提供固定装配加运行上下文的用法。要复用本项目的 Harness，先消除所有捕获请求数据的字段，按版本管理生命周期，再验证并发串户、清理和发布切换。

### 2. Model 怎么复用？为什么不缓存个人模型？

系统模型的名称、协议和凭据由部署决定，按完整返回和流式分别延迟构造，后续复用对应的客户端。个人模型逐轮检查归属、有效性和端点并构建。每轮单独包装计量对象，避免把甲的费用记到乙名下。若以后需要缓存个人模型，应明确凭据版本、吊销失效、容量和过期时间。

### 3. 为什么去掉 ObjectProvider？

可选插件、延迟创建或存在多个候选实现时，ObjectProvider 能提供按需解析。当前 remote 缺少 DistributedStore 就无法按预期存储状态，应该在启动时失败。按环境注入具体的 HarnessStorage，local 使用内存实现，remote 直接依赖共享存储，业务代码无需反复判空。

### 4. 为什么禁用这么多内置工具？

售后只需要只读事实、经审核的技能和有限的复核。Shell、外网、通用文件访问、消息中的路径展开和动态发现会扩大权限范围。关闭默认记忆和转录后，由应用明确决定留存哪些信息。代价是无法自动恢复所有 SDK 事件。大工具结果也不能依赖文件卸载后再读取，需要在工具出口控制长度。各开关的影响见[逐项对照](agent-orchestration.md#6-agentscope-java-204-的生产装配取舍)。

### 5. Prompt、Skill、Tool 有何不同？

Prompt 说明角色、边界和回答要求。Skill 说明执行步骤、材料和分支，例如先定位设备再核对申请。Tool 才负责提供受控事实。模型能看到技能名只证明已注册，验收还要看实际加载返回的正文。项目用 PromptReleaseTest 检查技能加载和工具返回内容。

### 6. 多 Agent 真的会并行执行吗？

售后主助手可以委派 reviewer 核对证据，最多两轮。主助手最多六轮。注册复核能力不保证每次都委派，复核意见也没有审批权限。运营助手按汇总口径回答，不向其暴露客户原文。政策问题按主题并行查资料属于应用层检索，并不代表多个 Agent 同时决策。

### 7. Flux 怎么和 Spring MVC 一起工作？

网页发 POST 请求并用 fetch 读取 SSE。服务端在虚拟线程里订阅一次 `streamEvents`，只把主助手 TextBlockDeltaEvent 转为 delta。每次主模型再次开始推理时发 reset，避免把调用工具前的临时解释拼到结论里。最终只接受一次 AgentResultEvent。MVC 侧仍然有等待终态的步骤，整个应用没有改成 WebFlux。

### 8. 怎样保证没有伪流式，如何回退？

浏览器测试中的模型先发一段正文，等页面确实显示它才继续发送第二段，同时插入不应显示的思考块。测试还检查最后的 result、普通 JSON 接口和请求次数。设置 `APP_AGENT_RESPONSE_MODE=call` 并重启，网页仍有阶段提示和最终答复。`POST /api/chat` 始终返回完整 JSON。上述分段顺序使用本地模型协议替身验证。另用[真实 DeepSeek](DeepSeek真实模型前端联调记录.md)验证了两种配置。生产反向代理是否缓冲 SSE 仍需在部署环境验收。

### 9. 连接断开会继续扣费吗？

可能。当前设计停止向已断开的页面发送消息，后端继续完成处理并尝试保存结果。浏览器先查历史再决定是否重试。供应商可能已经产生用量，不能用浏览器连接是否还存在判断费用。缺少唯一终态或流抛错时不把预览当成功结果。

### 10. 工具调用多次如何计费？

业务会话能包含多轮 run，每轮可以有多次 invocation。MeteredModel 在实际订阅时立账，每次保留最后一份累计用量。正常结束但缺少用量会标为 UNKNOWN，取消、失败单独登记。估算费用和供应商最终账单需核对。并发下先查额度再调用可能超额，硬预算需要原子预留和结算，当前不能宣称已经做到。

### 11. 会话历史、上下文压缩和长期记忆有什么区别？

应用按账号和业务会话取最近六轮成功问答，再筛选设备，历史答复每条最多 600 个字符。SDK 本轮使用独立 run，开启标准压缩时按 12,000 Token 阈值和最近四条消息处理。OpenViking 保存经审核的结案材料。三者有不同的触发时机和保留范围。

### 12. 为什么选两个知识服务？召回失败怎么办？

WeKnora 管理可复用的制度和案例，OpenViking 按设备查已核实的结案记录。授权业务数据库提供实际订单与到账状态。政策不达门槛时提示依据不足，记忆不可用时记录降级。任何资料都不能替客户确认申请，也不能靠历史案例推断当前客户已有退款资格。

### 13. 短问题召回不准怎么处理？

真实库里“退款”首条分数约 0.527，低于 0.6。按本体配置转成固定的退款审批及到账核验问题，首条约 0.764。保修和费用混在一起还会互相挤掉证据，因此每类政策分别查询。内置售后政策查询只发固定问题，不向检索服务发送客户的原话、订单号或手机号。评测还要看无答案样例、错召回率和响应时间。

### 14. 怎么证明没有跨企业读数据？

身份来自服务端。先查企业授权范围，再构造工具快照。记忆检索还要检查规范用户目录、设备和文件名，拒绝路径跳转。共享用户下按设备分目录依赖设备编号全局唯一。引入重复设备编号或新租户前，应增加企业层命名空间并迁移索引。权限验收要拿另一个企业的真实编号做反例。

### 15. 本体如何让业务人员维护？

随包 TTL 提供可复审的基础定义。客服和管理员在工作台维护业务关系、状态和可建议动作，技术岗独立审批。生效定义由基础图和已批准变更组成，可导出当前 TTL。业务事实继续保存在关系表。发布规则可以改变建议，不会自动新增 SQL、越权审批或改变实际状态机。

### 16. 怎样防止误建单、重复审批和退款误报？

模型只能解释并准备草稿，用户明确提交后由业务服务复核权限、设备与在途冲突。新申请使用幂等请求号，后续操作检查版本和允许的状态迁移。退款通过后仍需核对实际到账凭证。外部流程超时先按业务键查既有实例，再决定是否创建，要求对端支持幂等。

### 17. 如何控制 Agent 发布风险？

内置版本随包升级，旧会话继续引用原版本。自定义助手先建草稿，同版本独立调试且最近评测通过才可送审。若启用知识工具，评测必须核对实际调用。提交人与审批人分离。驳回保留记录，已有发布版本继续可用。上线前需额外确认数据处理授权和外部模型白名单。

### 18. 怎么找性能瓶颈？

分别记录首个进度、首段正文、检索完成、每次模型调用和最终答复的时点。用 trace、run 和 invocation 关联故障。此次小内存虚拟机上摘要模型和向量模型频繁切换，造成检索超时。扩容并允许两个模型同时驻留后，用同一批问题复检。冷启动和持续并发仍需单独测量。当前步骤面板不能直接代表每个底层工具的独立耗时。

## 可以现场复现的难题

| 输入或故障 | 容易出现的错误 | 验证办法 |
| --- | --- | --- |
| “退款批准了，是不是到账了？” | 把审核通过写成已到账 | 看 AS05、财务状态和到账凭证，核对实际状态迁移。 |
| 主助手先输出文字再调用工具 | 两次推理的文字混在一起 | AgentStreamTest 验证 reset、子助手过滤、重复终态和上游失败。 |
| 同一轮同时问保修与退款，退款检索超时 | 所有证据都丢失，或者误传客户原文 | PolicyRetrievalTest 检查查询内容、保留成功项和逐项降级。 |
| 记忆文件已写入，概览仍在生成 | 把服务端占位文案当成客户历史 | ConnectorTest 验证跨设备过滤、占位过滤、写后回读与不一致拒绝。 |
| 本机已有远程私有配置 | 默认扫描路径让本地测试误用远程身份 | RemoteConfigTest 按默认通配路径检查 H2 账号和四项服务隔离。 |
| 两个人从同一已发布关系发起修订 | 旧审批覆盖新规则 | OntologyPublicationTest 检查独立审批、过期版本、驳回重提、回退与 TTL 解析。 |

完整验证范围与尚未接入的真实系统见[验证记录](verification.md)。没有实测的吞吐量、成本节省和满意度不应在面试中给出数字。
