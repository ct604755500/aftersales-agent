# ONT-02 售后业务对象与表结构核对

[本体与字段](../src/main/resources/ontology/business.ttl) · [客户用语](../src/main/resources/ontology.ttl) · [程序如何加载](../src/main/java/com/aftersales/care/ontology/mapping/BusinessGraph.java) · [校验逻辑](../src/main/java/com/aftersales/care/ontology/mapping/BusinessSchema.java)

两个 TTL 文件都在使用。想知道“退钱”为什么被理解成“退款”，查客户用语。想知道“退款要核实哪些资料，审批记录和到账凭证在哪里”，查业务本体中的 `c:refund`、`c:REFUND_HISTORY`、`c:reviewedBy` 和 `c:paidBy`。

## 按原方案的 A 至 T 核对

以下对应 [早期差距记录](plan-gap-audit.md) 的业务关系图，按迁移 V1 至 V11 核对。一个服务单可以有多个申请，维修、退款、换货、投诉和费用复核分别保留自己的进度。表格中的字段用来定位业务数据，不列出每张表的所有列。

| 方案对象 | 本体标识 | 实际记录及判断方式 |
| --- | --- | --- |
| A 企业客户 | Enterprise | customer_account.id，服务单按 company 匹配企业 |
| B 客户联系人 | Contact | customer_contact.account_id 属于企业，service_profile.contact_id 指向本单联系人。还要核实授权 |
| C 销售订单 | SalesOrder | sales_order.sale_no 和 account_id。核对明细与企业后才能关联服务单 |
| D 订单明细 | OrderLine | sales_item.sale_no、line_no 和 device。delivered、accepted 可空 |
| E 设备档案 | Equipment | equipment.id。使用 service_case.device，不能把 submitted_device 当作已核实设备 |
| F 售后服务单 | ServiceCase | service_case.id。source_claim 可关联原申请，初次安排保存在 intake_snapshot |
| G 维修申请 | RepairRequest | claim.case_id 指向服务单，kind 为维修 |
| H 退款申请 | RefundRequest | claim.kind 为退款，return_request 记录申请和批准金额 |
| I 换货申请 | ExchangeRequest | claim.kind 为换货，return_request 记录替换信息和收货时间 |
| J 投诉单 | ComplaintCase | claim.kind 为投诉，关联 complaint_detail 的分类、优先级和承诺时间 |
| K 维修工单 | WorkOrder | repair_order.claim_id 关联维修申请，工程师可以暂未指定 |
| L 工程师 | Engineer | repair_order.engineer_id 对应 field_engineer.id |
| M 维修记录 | RepairResult | repair_result.work_id 对应工单，含结论、工时和费用 |
| N 投诉处理记录 | Handling | complaint_action 按 claim_id 查处理人、操作和时间 |
| O 投诉升级记录 | Escalation | complaint_action 中 action 为升级的记录，含级别、原因。不能把每次处理都算作升级 |
| P 退款审批 | RefundReview | refund_decision 按 claim_id 和 stage 分阶段记录审批 |
| Q 退款执行记录 | RefundTransfer | refund_transfer 按 claim_id 关联金额、流水号和渠道。审批同意不能证明已到账 |
| R 服务回访 | FollowUp | followup_result 按 claim_id 和 revision 记录评分、分类和反馈 |
| S 附件与证据 | Evidence | service_attachment.claim_id 指向申请。本体不含文件内容 |
| T 业务事件时间线 | Event | case_event.claim_id 按申请关联事件，seq 排序。整单需要汇总各申请 |

## 实际使用范围

- 任务规划器通过 BusinessGraph.route 获取对象、资料编号、技能、工具和工作流。资料编号保持兼容。例如，REFUND_HISTORY 现在能追溯到申请、分阶段审批和执行记录。识别为费用复核时使用 FeeReview。费用投诉 FeeComplaint 需要投诉单且分类为费用争议。
- `c:column` 表示可核对的字段，`c:match` 区分同表记录，`c:join` 说明相关字段应当如何相等。没有 join 的关系可以表示同一行内的属性、业务条件或能力关系。缺少订单线索时仍可先受理，不能编造关联记录。
- 这些声明用于解释和校验。资料清单不代表已读到资料。具体查询由现有服务和仓储执行，仍须按企业、角色、授权及状态校验。不会从 TTL 生成 SQL、允许任意工具或自动审批。历史对话中的已存计划保持原样。
- 目前没有独立的联系人授权历史、合同修订历史、换货物流全程、退款失败冲正流水及跨外部系统的统一时间线。设备编号采用本地 equipment.id，不能当作已经核实的厂家出厂序列号。真实企业、财务和流程数据仍需联调。

## 生产环境里如何变更

**客服和管理员**打开“服务运营 → 本体与能力”。展开“业务关系与关联条件”，在指定关系后点“编辑”，或点“新增关系”。选择起点、终点和名称。例如企业关联联系人时，可选择 customer_account.id 与 customer_contact.account_id，点“添加条件”。仅表达业务关系时允许留空。关联条件只用于描述和校验，不生成 SQL。已有多表关系可保留原条件。新条件须来自两端已登记的字段。

展开“业务状态与建议动作”编辑申请状态。状态值用于匹配业务记录，改显示名称不改原单。查询始终可用，现有状态的动作上限来自随包定义。例如取消勾选“待受理”的“撤回”后，审核发布前新提问仍可得到原建议，发布后任务提示不可执行。新增状态只有在业务系统实际返回相同状态值时才会匹配。真实流转、退款和权限继续由领域代码校验。

**提交与审核**　填写变更原因，保存草稿，核对前后差异，在“变更与审核”中提交。技术岗使用独立账号核对后填意见并通过或驳回。拒绝自审、越权、过期修订、重复审批和覆盖已更新的同一条目。被驳回的记录保留，作者可重新起草。通用规则对全平台生效，不写客户信息。客户不能打开本体或导出文件。

**存储与导出**　开发人员在版本库维护业务对象、字段、路由、能力上限与初始关系，别名仍由独立词表维护。V12 新建 ontology_head 与 ontology_change。发布时在同一事务中核对原值、记录审核人和批准内容、推进版本号。每轮提问读取同一版本的已发布项，与应用内的 business.ttl 合并，任务计划保存 ontologyRevision。版本 0 表示仅使用随包定义。生产备份应一并保留应用版本和数据库记录。

编辑岗与技术岗可点“导出已发布 TTL”，取得当前生效的 business-v{发布号}.ttl。文件包含业务对象、关系、状态、资料和路由。状态值使用 c:label，展示名称使用 rdfs:label。文件不包含意图别名、草稿、审核意见或业务单据。下载前若发生新发布，需刷新后重新核对。导出是当前业务图的快照，无法代替变更记录和数据库备份。运行时不读取用户上传的文件。

**回退**　修改已有条目时，可从历史记录按修改前的内容重新起草。在线新增的条目可以申请停用。两者均需重新送审。已发布的历史不能原地修改。应用回退前确认旧版对 V12 的 Flyway 兼容性，暂停维护并备份，使用兼容版本恢复。不要删除迁移记录。具体单据的客户、设备、订单关联仍从原业务入口办理。

## 验证步骤

1. 运行 tools/verify.ps1。BusinessOntologyTest 对照隔离 H2 的实际列和费用复核、投诉记录，BusinessSchemaTest 拒绝错误字段与缺失资料来源。OntologyPublicationTest 覆盖越权、自审、冲突、重复操作、驳回、重提、状态建议、回退和导出后用 Jena 重新解析。
2. 运行 tools/verify-browser.ps1。独立内存库中分别以客服、技术和管理员登录，检查实际字段选择、修订、送审、通过、查看生效版本、TTL 下载和状态维护。
3. 在目标环境上线前，使用获准的 PostgreSQL 测试库和脱敏备份验证 Flyway 升级、备份还原、并发审批及多实例一致性。只在部署版本一致时允许编辑发布。
