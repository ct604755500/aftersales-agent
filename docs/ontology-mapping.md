# ONT-02 售后业务对象与表结构核对

[本体与字段](../src/main/resources/ontology/business.ttl) · [客户用语](../src/main/resources/ontology.ttl) · [程序如何加载](../src/main/java/com/lanhao/care/ontology/mapping/BusinessGraph.java) · [校验逻辑](../src/main/java/com/lanhao/care/ontology/mapping/BusinessSchema.java)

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

## 验证步骤

1. 在项目目录运行 `./tools/verify.ps1 -Offline`。BusinessOntologyTest 读取 Flyway 在隔离 H2 中创建的当前 schema，核对字段和 A 至 T 的关键列。对同一单同时提交费用复核和收费投诉，预期得到两项申请、一条费用争议投诉详情，测试结束回滚。
2. BusinessSchemaTest 在内存副本中将关联列改为不存在的名称、移除退款资料来源，预期都被拒绝。启动时检查的是本体内部声明，实际列名比对在测试阶段进行。
3. 在新构建的本地服务中以工作人员身份打开“服务运营 → 本体与能力”。展开“业务对象与字段”查看费用复核与费用投诉的区分条件。展开“业务关系与关联条件”核对本单联系人和企业的关联。展开“核查资料的来源”查看退款的三类记录。
4. 使用客户会话请求 `GET /api/agents/ontology` 应被拒绝。工作人员仅获取字段和规则说明，不返回客户记录。页面回归使用 `./tools/verify-browser.ps1`，需本机已提供 Playwright 和 Chromium。

本次未改数据库，发布时同步替换含 TTL、Java 和静态页面的应用包并重启。回退使用同一环境的上一版完整应用包，不单独替换 TTL。
