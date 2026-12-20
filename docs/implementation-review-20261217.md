# 售后 Agent 方案对照核查 · 2026-12-17

**当前只实现了部分方案。** 本地可以办理主要售后流程，仍有影响派工、送审、业务查询、意图识别和回访统计的缺陷。建议先处理下表 01–06 再做业务试运行。未修改业务实现，报告中的修复要求均待实施。

## 核查依据与边界

- 对照用户原文《这次我建议对整体方案做一次架构层面的调整》第一至十三章、两张本体与关系图、[原话回放集](plan-replay.tsv)和后续明确的范围调整。[历史差距基线](plan-gap-audit.md)反映 V5，本报告核对的是当前 aftersales-agent、V1–V11 迁移和最新配置。
- 沿用单体与内置前端，设备只查询，模型配置与密钥独立，Skill、Prompt 和专属工具归助手。用户级资源市场、设备管理、拆分三工程均不算缺失。没有实际企业流程模板时，先验代码和接口约定，外部联调单列。
- 运行 `./tools/verify.ps1 -Offline`，44 个测试通过，0 失败、0 异常、0 跳过，打包检查通过。另用 Spring Boot 服务层、local 配置、全新 H2 内存库、合成客户、rules 模式检查 17 轮对话和交易边界。临时程序调用真实应用服务，未调用真实模型或远程依赖。浏览器、生产数据库和外部工作流本次未重测。
- 下表“实测”均在隔离环境复现。“代码”表示可定位到具体实现，但没有复现完整外部运行链路。原有测试通过不代表以下反例通过。

## 首批应修复的缺口

| 编号与证据 | 复现及结果 | 原因与修复验收 |
| --- | --- | --- |
| 01 实测 · 无人也能派工和完工 | 在内存库将全部工程师标为不可用。对 LH-003 申请维修、受理、派工，备注“明日上午到场”，再办结。工单先后为已派工、已完工，engineer_id 始终为空。 | [派工实现](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcFulfilmentStore.java#L174)在无候选时允许待调度，后续 [派工与完工](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcFulfilmentStore.java#L374)未重查实际人员。应在事务内校验人员、区域、能力和容量，人员离岗或满载时保持待调度，不写完工记录。 |
| 02 实测 · 缺少费用凭证仍能送审 | 创建 LH-003 费用复核并受理。预审返回缺报价单、收费凭证，客服按最新版本送审，状态变成待审批。 | [材料规则](../src/main/java/com/aftersales/care/domain/contract/DocumentPolicy.java)要求这两项，[送审入口](../src/main/java/com/aftersales/care/application/complaint/ClaimService.java#L81)只针对退款复查。应统一校验，缺件时保持原状态，不生成外部任务。如果允许例外，需要有权限的人工说明并留痕。 |
| 03 实测 · 历史记录被截断 | LH-005 原本能查到 HIST-006 已完成退款，LH-001 有在途维修。给同一企业追加 501 条更新时间更晚的已完成投诉。再问退款得到“未查到授权范围内的记录”，申请维修则生成待确认草稿。 | [列表查询](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcClaimRepository.java#L31)最多 500 条，[任务规划](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L105)复用列表。应按企业、单号、设备、类型、状态定向查询，并测试超过 500 条的情况。提交层仍有防重，本次没有实际生成重复工单。 |
| 04 实测 · 明确单号未锁定目标 | 提问“请查询服务单 HIST-006 的进度”，返回多张单，包含其他投诉、费用复核和维修。均为同企业数据。 | [任务匹配](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L156)主要识别设备、地点和销售订单。[进度查询](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L196)按类型和设备筛选并取前五条。明确单号时应精确匹配服务单或子申请，越权和不存在时不得回退到全量列表。 |
| 05 实测 · 多设备的禁止指令和升级动作相互影响 | “一号车间的设备不要上门，三号车间的设备请安排人过来维修”，三号任务带有禁止派工标志。“一号车间我要升级投诉，三号车间我要投诉设备故障”，三号的投诉消失，出现维修申请。“三号车间的设备坏了，帮我申请维修，一号车间的投诉不要撤销”，生成了新投诉草稿。 | [解析与排除规则](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L30)把部分限制应用于整句话，出现升级时全局删除新投诉。应按分句、对象和动作保留约束，支持前后两种否定语序，禁止在没有明确申请意图时生成草稿。以上均为计划错误，没有自动提交。 |
| 06 实测 · 无任务可重复登记回访 | 已完成的 HIST-006-退款无 FOLLOW_UP 任务。客服连续两次按最新版本登记 5 分、已解决，回访记录由 0 增至 2。 | [回访校验](../src/main/java/com/aftersales/care/domain/complaint/ClaimTransition.java#L104)只检查已完成和人员身份，[结束任务](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcJobRepository.java#L34)未检查更新行数。应按回访任务或服务轮次防重，补录需要独立入口和原因。重复提交不得影响满意度。 |
| 07 实测 · 跨会话可能误选旧工单 | 在 LH-003 提出维修但未提交，同会话追问“这是昨天那台机器的问题视频。另外，之前留的联系人出差了，换成我们车间主任。”返回 LH-003 待选事项。新会话重复追问，系统转而推荐 LH-001 的在途维修作为补充和变更对象。 | [近期记录](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcConversationStore.java#L25)限同会话最近六次成功问答。无设备时可能直接选取唯一在途记录。应区分未提交草稿和已受理单，证据不足先询问。新会话只展示授权候选，确认前不得把材料归到旧单。 |
| 08 实测及代码 · 流程标识与实际操作不一致 | 查询退款和撤回退款都返回 WF06，查询维修返回 WF02。检查已加载状态集合，未找到“待执行”，而换货、费用复核审批通过会进入该状态。 | [路由](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L190)只取诉求类型，[批准后的状态](../src/main/java/com/aftersales/care/domain/complaint/Claim.java)与 [业务本体](../src/main/resources/ontology/business.ttl)不完整对应。需按对象和动作选择流程，核对所有可达状态和角色允许动作。未观察到查询实际触发审批。 |

## 十个业务场景及十条工作流

| 原方案场景 | 已有能力 | 距原方案仍缺的部分 |
| --- | --- | --- |
| 1 维修申请 · WF01/02/05 | 设备候选、保修、历史、客户确认、防重、工程师负载排序 | 未提交草稿的跨天恢复、首次联系人确认、无可用工程师处置。按历史次数提示重复，尚未结合配件和故障结论判断是否同一问题 |
| 2 超时投诉 · WF03/04/07 | 受理与联系计时、工作日历、临期提示、主管升级、重复催办关注 | 提醒主要记录在站内。外部发送、送达回执、失败补发及关注任务的完整处理结果待补。超时升级还应同步核对投诉层级和承诺时间 |
| 3 多次维修退款 · WF05/06/07 | 本地预审、金额检查、分岗审批、登记到账、客户确认。已完成退款实测拒绝直接撤回 | 申请前缺交付、配件、责任认定和政策出处的统一材料摘要。外部审批只收状态及实例编号，不能表达部分核准、分级意见、拒绝原因和退款冲正。到账靠人工登记 |
| 4 收费争议 · WF03/06 | 区分费用复核与费用投诉，读取费用与报价确认 | 见 02。保修起止、配件范围、特殊合同优先级与政策冲突处理仍不完整 |
| 5 补充和改约 · WF01/02/07 | 授权联系人、附件、改约待协调、版本冲突检查 | 见 07。附件校验以类型、文件头和摘要为主，未做内容真实性或恶意文件检测。协调后缺人员接单与客户二次确认记录 |
| 6 多项诉求 · 跨流程 | 原场景实测拆出 LH-001 维修、LH-002 费用复核、LH-005 退款查询，保留分项结果 | 见 05。每项任务仍共享单轮计划和单次回答，未见独立执行状态、失败重试、分项继续和结果合并机制 |
| 7 撤回与改办 · WF01/06 | 状态机阻止撤销已完成退款，维修另行确认 | 尚无已进入财务执行后的差错处理、冲正、补偿任务及与新维修请求的完整串联 |
| 8 投诉升级 · WF03/04 | 历史次数和停产影响定优、升级记录、主管办理 | 尚未综合上次承诺、履约记录、未结事项和时间线形成可复核的升级依据。多设备时可能误删其他诉求 |
| 9 回访和复发 · WF08/09 | 客户确认后预约回访，支持评分、分类、维修或投诉重开、知识待审 | 见 06。复发或新问题主要靠人工选择，结案归档只取操作与时间。未自动形成含原因、措施、效果的审核案例或同步远端撤回 |
| 10 运营分析 · WF10 | 日报、近两段 30 日、完整周和月对照、超时、重复维修及回访统计 | 当前按分类和处理人汇总，尚不能替代责任部门分析。缺有证据的改进建议、独立周报调度与分发。重复回访会干扰统计 |

## 技术实施核对

以下为代码核对，除明确写出实测的部分外，不作为外部联调结果。

| 范围 | 当前实现与证据 | 下一步验收要求 |
| --- | --- | --- |
| 第 1、3 章 数据和本体 | [A–T 映射](ontology-mapping.md)覆盖 20 个对象，字段和关联有校验。[TaskPlanner.evidence](../src/main/java/com/aftersales/care/application/conversation/TaskPlanner.java#L290)仅按部分资料编号组装历史、报价和合同等事实。资料清单不保证已查询，也不代表资格通过 | 对每个要求的事实返回来源、实际值、缺失或无权状态。检查全部审批状态、动作和用途。补授权有效期、合同版本、换货物流和跨系统业务事件。保留人工确认 |
| 第 4 章 工作流和恢复 | [企业接口](../src/main/java/com/aftersales/care/infrastructure/approval/HttpApprovalGateway.java)按业务键查询再创建，支持轮询、任务租约和人工重试。[外部批准](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcJobRepository.java#L223)将申请金额整体作为批准金额。只记录已批准，不等于已付款 | 正式启用前明确对端是否保证原金额全额批准。若可部分批准，应返回核准金额、币种、意见和审批流水，金额不明时禁止进入可登记到账状态。验证重复回执、迟到、撤回冲突、对端已成功但本端超时。按约定真实模板联调后置 |
| 第 5–7、10 章 Agent 平台 | [AgentCatalog](../src/main/java/com/aftersales/care/application/catalog/AgentCatalog.java)支持助手级草稿、一份技能、提示词、模型策略、上下文开关和知识源。[发布校验](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcReleaseReviews.java)检查独立调试与同版本评测，保留版本 | 尚不能按发布版本固定多个技能、知识库快照、本体、工具权限、工作流和预算。内置业务能力仍由代码绑定。新发布版本需可核对完整依赖和回退，旧对话不能随全局资源变动失去可复现性 |
| HarnessAgent、子 Agent、Permission、工作区 | [AgentEngine](../src/main/java/com/aftersales/care/agent/harness/AgentEngine.java#L72)每次创建独立工作区、安装技能、按助手注册只读工具。[工具权限](../src/main/java/com/aftersales/care/agent/permission/AgentPermissions.java)严格允许列表。售后注册一个可选证据复核子助手 | 未验证真实模型是否在应复核时调用子助手，是否正确处理超时、证据不足、错误工具参数。需建立父子调用记录和对照用例。工作区不自动加载上轮全部内容 |
| 长期记忆与压缩 | [上下文组装](../src/main/java/com/aftersales/care/application/conversation/ConversationService.java#L170)使用近期历史，单条历史答复取前 600 字符。HarnessAgent 关闭 SDK 转录、工作区自动上下文和记忆钩子，压缩按版本开关。[归档](../src/main/java/com/aftersales/care/memory/extraction/MemoryArchiver.java)先写远端再更新本地审核状态 | 归档时如遇重开或版本变化，本地可能拒绝标记，但远端已写入。需核对远端过期文件撤销与重试。测压缩开关前后的事实保留、上下文长度、费用和工具路径。关闭压缩不能恢复应用层已截掉的历史。2026-12-19 对照 2.0.4 源码复核，SDK 状态持久化仍生效。 |
| OpenViking 与 WeKnora | [检索入口](../src/main/java/com/aftersales/care/memory/retrieval/EvidenceRetriever.java)在模型模式按条件召回。OpenViking 读取目录摘要、概览与首个合规命中的正文。WeKnora 售后检索用归一化意图词，[知识助手](../src/main/java/com/aftersales/care/application/catalog/KnowledgeService.java#L39)可传原问题。四项远程配置已进入 application.yml | OpenViking 默认关闭。未验证实际 L0/L1 异步生成、L2 命中率和授权隔离。验证外部索引更新和撤回、检索失败降级、知识来源引用准确率。原问题送远端前需要明确脱敏规则和出站范围 |
| 第 8–9 章 模型、密钥、账本 | [MeteredModel](../src/main/java/com/aftersales/care/agent/hook/MeteredModel.java)逐次调用计费，检查个人凭据有效性和累计用量。[账本](../src/main/java/com/aftersales/care/infrastructure/persistence/JdbcUsageLedger.java)保存单价快照、未知用量、平台与个人承担方。当前使用系统模型、个人配置或固定系统策略 | 软额度先读后用，并发时可能同时放行。缺组织预算、预占与释放、独立告警、价格生效版本、供应商账单自动核对和父子调用类型归因。未提供可配置的多平台模型白名单。不能按硬额度验收 |
| 第 11 章 前端、身份和部署 | 已有业务办理、服务运营、工作流、模型和密钥、评测、消费及追踪页面。[账号](../src/main/java/com/aftersales/care/application/identity/AccountService.java)使用固定身份映射，缺正式组织权限同步 | 用真实企业与岗位验证跨企业、跨部门、离岗撤权及会话失效。后台功能合并到单体符合修订，不要求逐项恢复旧菜单 |
| 第 12–13 章 评测、监控与失败恢复 | [规则评测](../src/main/java/com/aftersales/care/evaluation/runner/EvaluationRunner.java)主要测解析器。[模型评测](../src/main/java/com/aftersales/care/evaluation/runner/ModelEvaluator.java)每题新会话，按词句、工具、次数、耗时评分。对话异常时保存分数的代码未执行。[启动恢复](../src/main/java/com/aftersales/care/application/conversation/StartupRecovery.java)按单实例清理未结束记录 | 评测失败和超时也应入分母，验证失败后旧通过结果不能误用于发布。补多轮、负例、合同依据、完整业务结果、最短工具路径与耗时分位。第二个实例启动前需要实例归属、心跳与超时判断，避免把仍活跃的请求标记为中断或费用未知 |
| 追踪与流式体验 | [ChatStream](../src/main/java/com/aftersales/care/api/conversation/ChatStream.java)推送阶段和最终答复，客户端断开后停止发送。工具步骤从对话开始时间计算，不能直接当作单次工具耗时 | 未验证断开后可取消实际推理及尾部计费。分别记录首个进度、首个模型输出、工具独立耗时和总时长。验证真实链路导出、报警、失败恢复和压力场景 |

## 建议的验收顺序

1. 在隔离库把 01–08 改成自动化反例。断言对话任务、授权范围、实际表记录、任务状态和通知副作用。对照正例确认材料齐全、工程师有效、同单单次回访仍可办理。高风险误写、跨企业读取、重复资金动作不得出现。
2. 完成订单、维修、材料、审批、财务、回访和知识归档的同一业务案例回放。对部分失败保存已完成任务，恢复时只重试未完成部分。保留原始证据和流程编号。
3. 在远程隔离环境验证 PostgreSQL、Redis、OpenViking、WeKnora、供应商模型和企业流程接口。使用脱敏用例，记录模型、版本、知识快照、数据规模及并发度。严禁在生产环境通过真实付款验证重试。
4. 分场景报告任务正确率、宏 F1、草稿误发率、证据引用正确率、工具路径、每单成本、P50/P95/P99、失败率及恢复时长。当前没有真实模型准确率和性能基线，不能把自动化测试通过率当作线上准确率。

本轮只做核查和记录。检查日志在本次构建的 target/plan-audit-verify.log、target/plan-audit.log，临时服务层检查程序为 target/PlanAudit.java。target 会在清理构建时移除，以上表格已保留关键输入、结果和复验条件。没有变更数据库迁移、生产代码、运行中的服务或远程资源。
