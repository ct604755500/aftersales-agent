# 售后与 Agent 工作台

Java 21、Spring Boot 3.5.16、AgentScope Java 2.0.4。一个 JVM 提供静态网页、同源 REST、模型运行与后台任务。无需 Node、Redis、外部模型即可验证售后业务。当前交付是单机开发基线，未完成真实客户、财务和企业流程系统联调。

## 启动

在本目录执行，要求 JDK 21 与 Maven 3.8.8+。

```powershell
mvn -B -ntp verify
java -jar target/aftersales-agent-0.1.0-SNAPSHOT.jar
```

若依赖和插件已缓存，可执行 `./tools/verify.ps1 -Offline`。可直接在 IDE 运行 `com.aftersales.care.CareApplication`，工作目录设项目根。打开 [本地工作台](http://127.0.0.1:8096/)。运行中的 jar 在 Windows 下会被占用，重新构建前可先复制到 data 目录，再从根目录启动副本。

| 本地账号 | 初始密码 | 可验证范围 |
| --- | --- | --- |
| client | local-client | 华东钣金，一至五号车间 |
| other | local-other | 新远制造，隔离对照 |
| service | local-service | 客服、派工、送审、分析 |
| admin | local-admin | 售后主管审批、知识归档、Agent 版本、响应规则 |
| technical | local-technical | 退款技术审核、Agent 版本复核 |
| commercial | local-commercial | 商务审核 |
| finance | local-finance | 财务审核、核验到账、平台推理对账 |

本地仅监听回环地址。首次启动生成 data/care.mv.db 和 config/vault-local.key，后者仅为本地开发便利。备份时分开保管。测试账号、仿真数据和本地文件密钥不得直接上线。远端选择 remote，详见接入说明。

## 先走一遍业务

client 登录 → 智能助手 → 输入“三号车间请帮我申请维修和退款” → 核对申请 → 确认提交 → 只撤回退款。换 service 账号受理维修并派工。首次使用默认是本地规则模式，没有模型费用。使用系统模型时由部署环境提供 DASHSCOPE_API_KEY，个人模型需先绑定个人密钥。

系统模型默认每次调用最多输出 4096 Token，包含当前 DeepSeek 的推理用量。一次提问可能因为查询工具调用模型多次。通过 `APP_AGENT_MAX_TOKENS` 调整上限，修改后重启应用。输入框仍限制 1500 个字符。当前百炼 DeepSeek V4 兼容接口默认开启思考，可用 `APP_AGENT_DASHSCOPE_THINKING=false` 关闭。参见[真实模型前端联调记录](docs/DeepSeek真实模型前端联调记录.md)。

四项服务的地址、开关和凭据入口见 [application.yml 的 remote 段](src/main/resources/application.yml)。当前虚拟机的 PostgreSQL 和 Redis 使用直连，WeKnora 和 OpenViking 使用本地转发。换机时安全转移已有的 config/aftersales-agent-local/remote/application.yml，或按[集成说明](docs/integration.md)注入环境变量。项目根目录执行 `./tools/start-remote.ps1 -CheckOnly` 检查参数，再执行 `./tools/start-remote.ps1 -EnableMemory` 启动远程配置并启用长期记忆。私有文件会覆盖主配置同名项。数据库、Redis、知识库和上下文服务在本机已配置，系统推理还需要部署侧提供 DASHSCOPE_API_KEY。启动前确认 8096 端口可用。

网页默认使用 `app.agent.response-mode=flux`，逐段预览主助手正文。设置 `APP_AGENT_RESPONSE_MODE=call` 后重启可关闭增量预览。两种模式都通过 SSE 返回最终结果。直接调用 `POST /api/chat` 始终获得完整 JSON。规则模式不会生成模型片段。

- [运维信息与组件连接手册，含虚拟机 SSH 登录和故障排查](docs/运维信息与组件连接手册.md)
- [WeKnora 文件处理流程图与 16 份知识资料](docs/WeKnora售后知识库与文件处理流程.md)
- [OpenViking 部署后账号与上下文接入指南](docs/OpenViking部署后账号与上下文接入指南.md)
- [AgentScope 技术架构与面试问答](docs/AgentScope技术架构.md)
- [按原方案核验实现、证据和边界](docs/delivery.md)
- [开发技能、历史问题与门禁](docs/engineering.md)
- [逐步验收与预期结果](docs/acceptance.md)
- [售后 Agent 编排与提示词说明](docs/售后Agent编排与提示词说明.md)
- [跟着一次请求读懂 Agent 编排和本体加载](docs/agent-orchestration.md)
- [架构、数据流及 Agent 能力地图](docs/architecture.md)
- [环境配置、企业流程接口和故障恢复](docs/integration.md)
- [实测证据及未联调清单](docs/verification.md)
- [AI 开发规范](AGENTS.md)

## 维护业务本体

进入 **服务运营 → 本体与能力**。客服、管理员可以编辑业务关系、申请状态和允许建议的动作，技术岗独立审批。发布后可导出 TTL。基础图随包发布，批准的修订与历史保存在同一业务库。具体步骤见[本体维护与回退](docs/ontology-mapping.md)。

## 源码地图

从 src/main/java/com/aftersales/care 进入。根包只有 CareApplication。

- api 接收请求。application 负责授权、事务和用例编排。domain 保存业务规则。以 ClaimController → ClaimService → ClaimTransition 为例。infrastructure 实现数据库、Redis、知识库和外部流程接口。
- agent 装配 HarnessAgent、Prompt、Skill、工具和子 Agent。ontology 解释意图，memory 管理上下文和归档。workflow 负责任务租约、执行和恢复。evaluation 与 observability 分别负责评测和追踪。
- [需求与实现对照](docs/scope.md) 说明各阶段的入口和限制。售后支持无订单先提单、补核线索、上传材料、撤回单项、转投诉、费用复核、审批、回访和复发。设备只读查询。
- src/main/resources/static 内的 HTML、JS、CSS 同包发布。单独抽离前端时保留 /api 同源反向代理和 Cookie。
- db/migration 归 Flyway 管理。resources/agents 随业务 Agent 交付，.agents/skills 只给开发者使用。
