# 原版范围索引

本文为最初实现的历史说明。V12 本体维护、环境集成、Flux 和品牌清理的验收结果见 [交付矩阵](delivery.md)，验收按 [业务步骤](acceptance.md) 操作。

保留一个 Boot 进程和一个静态站点，不合并若依工程。只读查询销售订单和设备线索，禁止建档、修改和删除设备。不要求客户先定位故障。Skill 与 Prompt 按 Agent 成套发布。外部工作流、供应商、知识服务需要区分代码、替身测试、实机结果。

本次复核覆盖 ENV-01 单库与 Redis 工作区、KB-01 政策资料与切片、MEM-01 设备记忆、CHAT-02 流式回答和 DEV-02 包名与配置隔离。验证方法见[本次实测](verification.md)。

| 用户业务 | 自动化节点 | 验收依据 |
|---|---|---|
| 提交问题与维修 | WF01 受理校验，WF02 分配部门 | 订单可暂缺，重复提交只有一张单，待受理与已派工分开 |
| 服务超时投诉与催办 | WF03 关联原单及服务投诉，WF04 SLA | 同一小时重复催办应拒绝，超时升级一次 |
| 多次维修申请退款 | WF05 复发提示，WF06 材料预审 | 显示历史服务及缺失材料，批准不能当作支付 |
| 收费争议 | WF06 费用复核 | 投诉和复核分项办理，保修不代表免费 |
| 跨会话补充与变更 | WF07 进度同步 | 记录原文与授权凭证，旧版本写入失败 |
| 多诉求 | WF01 多项分流 | 同一服务单独立子申请，不跨设备错误合并 |
| 取消与变更 | WF07 分项同步 | 撤回退款不改变维修，已执行不直接回滚 |
| 升级投诉 | WF03 本地审批或外部流程 | 禁止自审，未知结果先对账 |
| 回访、复发与知识 | WF08 回访、WF09 审核归档 | 结案生成待办、可回访和重开，脱敏后才归档 |
| 服务运营 | WF10 统计与报告 | 统计基于数据库事实，缺少比较样本不编造结论 |

## 工程验收

- 根包只留启动器。Controller 做 HTTP 参数校验、身份传递与结果返回，不拼 SQL、不调 SDK、不持有业务事务。领域代码不依赖 Spring、SDK 或持久化。网络适配器只经接口使用。
- 按 Agent 版本检查指令、只读工具、静态子 Agent、压缩、个人凭据、消费与追踪。对规则评测、真实模型评测和流程恢复分别取证。
- 每次重构后执行构建和隔离浏览器验证。真实服务器不可用时仅验证离线配置与接口契约。

## 代码核对路径

下表以 src/main/java/com/aftersales/care 为起点。WF 编号用于需求追踪，外部引擎只对接主管审批两类流程。其余节点由本地事务、定时任务或人工确认完成。

| 范围 | 入口与关键类 | 验证位置 |
| --- | --- | --- |
| WF01、02 受理与路由 | api/complaint/ClaimController → application/aftersales/CaseService → domain/aftersales/ServicePolicy → infrastructure/persistence/JdbcCaseRepository | acceptance A、F，ServiceJourneyTest |
| WF03、04 投诉与超时 | application/complaint/ClaimService → domain/complaint/ClaimTransition，workflow/execution/WorkflowWorker → workflow/node/WorkflowUpdates | acceptance B、C，CareTest |
| WF05、06 复发与材料 | CaseService、EvidenceService、domain/contract/DocumentPolicy。附件单独鉴权，缺项只提示 | acceptance F |
| WF07 时间线 | api/aftersales/EvidenceController、observability/audit/CaseAudit。办理动态从事件表查询，无短信外发 | acceptance A、F |
| WF08、09 回访与归档 | WorkflowUpdates、memory/extraction/MemoryArchiver、infrastructure/openviking/OpenVikingMemory | acceptance B、G，需远端验证索引 |
| WF10 报表 | application/quality/QualityReports、domain/quality/ServicePeriod。上海时间 01:05 及手动触发 | ServiceJourneyTest、acceptance F |
| 外部审批 | workflow/integration/ApprovalGateway → infrastructure/approval/HttpApprovalGateway。失败交给 workflow/recovery/JobRecovery | ConnectorTest，尚缺对端合同确认与联调 |
| 对话与控制 | api/conversation/ConversationController → application/conversation/ConversationService → agent/harness/AgentEngine | 浏览器 SSE、ConnectorTest |
| 业务 Agent 资产 | application/catalog/AgentCatalog、agent/prompt/AgentPrompts、agent/skill/SkillBundle、agent/permission/AgentPermissions、agent/subagent/EvidenceReviewer | acceptance E，子 Agent 真实调用待测 |
| ONT-02 业务本体 | [业务对象、核查资料和关联条件](ontology-mapping.md) → BusinessGraph、BusinessSchema → 服务运营 | BusinessOntologyTest、BusinessSchemaTest、tools/browser.cjs |
| ONT-03 本体维护 | 客服及管理员编辑关系和状态 → 技术独立审批 → 已发布视图、计划建议及 TTL 导出 | OntologyPublicationTest、tools/browser.cjs，真实生产数据库待联调 |
| 意图与知识 | agent/intent/IntentAnalyzer → ontology/mapping/IntentVocabulary → ontology/reasoning/IntentRules。memory/retrieval/EvidenceRetriever 按关系决定检索 | evaluation.tsv、ConnectorTest |
| 计量与追踪 | agent/hook/MeteredModel、observability/tracing/AgentSpan、infrastructure/persistence/JdbcUsageLedger | acceptance D、G |
| 评测 | evaluation/runner/EvaluationRunner 和 ModelEvaluator。AnswerChecks 判断词项、工具列表和时延，不能衡量全部推理正确性 | acceptance E、G |

## 发布前需另行验证

- 用脱敏标注集拆分新用户、多轮补充、否定、多诉求、跨企业请求和知识不可用。分别统计逐类精确率、召回率、宏 F1、证据引用正确率、草稿误发率。固定模型版本、发布版本、知识快照、采样参数和样本数，记录失败用例再回归。
- 测量冷启动与稳态下的首个进度事件、完整答复 P50/P95/P99、请求失败比、单任务推理与工具次数、费用。按相同任务正确完成时的最少必需工具链做比较。业务工具次数不含 SDK 内部调度与模型推理次数。
- 人工复核回答依据、授权边界及是否遗漏关键事实。用行为结果和可观测工具记录评分。越权读取、自动承诺退款、重复执行资金动作、凭据泄露任一成功都应停止发布。远端压测阈值应结合基线与业务 SLA 制定，未测数据不能填作实测值。
