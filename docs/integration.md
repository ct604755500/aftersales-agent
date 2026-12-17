# 配置与外部契约

## 环境边界

| 配置 | 使用方式 |
| --- | --- |
| local 默认 | 回环地址 8096，H2 文件库，首次种子数据，无需调用远程服务 |
| remote | 从 application.yml 的 remote 段加载四项服务、工作区和模型参数，兼容外部私有文件 |
| test | JUnit 显式设置 H2 内存 URL。连接器测试只请求回环 HTTP 服务 |

配置来自同级 complaint-agent-assistant/src/main/resources/application.yml。未复制旧日志令牌、旧迁移、旧构建产物和本地凭证存档。config/legacy-local.yml 仅在本机，禁止提交和复制进容器镜像。原配置有回环地址的部分仍按原值保留，恢复环境后请确认转发或覆盖实际服务地址。新服务使用独立的数据库 schema、Redis 前缀与 OpenViking 根目录，工作目录使用 app.memory.workspace 下每次独立的临时子目录。Redis 在 app.memory.key-prefix 后追加 care:workspace:v1:。

远程联调前在隔离 PostgreSQL 数据库预建 care 并授权对应数据库用户，或允许 Flyway 创建该 schema。已有表不做覆盖或 baseline。Hikari 的 search_path 设置为 care。远程不导入样例，没有订单线索时客户可以直接提交售后。设备只通过 EquipmentRepository 读取，当前实现查本库投影，实际销售系统需提供授权数据。客户与账号仍为固定映射，上线前应替换为真实企业身份和设备授权数据。

- 通过安全环境配置注入 CARE_CLIENT_PASSWORD、CARE_OTHER_PASSWORD、CARE_SERVICE_PASSWORD、CARE_ADMIN_PASSWORD。remote 未配置密码的账号不可登录。
- CARE_MASTER_KEY 由 32 字节随机数据 Base64 编码。远端没有主密钥时拒绝保存个人 Key。本地生成的 config/vault-local.key 不应随数据库分发或无迁移替换。
- SPRING_DATASOURCE_URL、SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD、SPRING_DATA_REDIS_HOST、SPRING_DATA_REDIS_PORT、SPRING_DATA_REDIS_PASSWORD 可覆盖数据库和 Redis。
- 供应商系统模型沿用 app.agent.model-name、api-key、base-url，使用 DashScope 原生 SDK。个人模型使用 OpenAI 兼容 SDK。care.allowed-hosts 为部署侧主机白名单，care.endpoints.<host> 可由部署方指定服务根路径。生产需进一步在出口限制目的地。remote 的内置业务助手默认只允许系统模型或本地规则，经过数据授权评审再放开 care.allow-personal-business-models。
- WeKnora 使用 WEKNORA_ENABLED、WEKNORA_BASE_URL、WEKNORA_API_KEY 和 WEKNORA_KNOWLEDGE_BASE_ID，按旧 API 根路径 POST /knowledge-search，X-API-Key 鉴权。仅传规范化类别。实际库权限和接口版本有待核验。
- OpenViking 通过 OPENVIKING_ENABLED、OPENVIKING_BASE_URL、OPENVIKING_API_KEY、OPENVIKING_NAMESPACE 配置。按原服务私有目录约定创建独立根，使用 /api/v1/fs/mkdir、/content/batch-write、/search/find、/content/abstract、/content/overview、/content/read 等接口。需核对服务器对私有 URI、批写和语义处理的支持。
- 开启 remote 后使用 RedisDistributedStore.fromJedis 和 RemoteFilesystemSpec，使用隔离的工作区键。只使用独立 Redis，不支持集群认证或多副本接管。

### 主配置与私有文件

[application.yml](../src/main/resources/application.yml) 的第二段通过 `spring.config.activate.on-profile: remote` 启用。默认 `local` 不导入私有文件。[application-remote.yml](../src/main/resources/application-remote.yml) 只负责关闭样例数据、限制个人模型并开启 Redis 健康检查。

| 用途 | 主配置位置 | 必要凭据或开关 |
| --- | --- | --- |
| PostgreSQL | spring.datasource | SPRING_DATASOURCE_USERNAME、SPRING_DATASOURCE_PASSWORD |
| Redis 共享工作区 | spring.data.redis 和 app.memory | SPRING_DATA_REDIS_PASSWORD，兼容 REDIS_PASSWORD |
| OpenViking 长期记忆 | app.openviking | OPENVIKING_API_KEY，原配置默认关闭，启用时设 OPENVIKING_ENABLED=true |
| WeKnora 知识库 | app.policy-knowledge | WEKNORA_API_KEY、WEKNORA_KNOWLEDGE_BASE_ID，默认开启 |

旧版 `config/legacy-local.yml` 可直接使用。该文件里的同名配置会覆盖主配置，包括地址和开关。若修改主配置后没有生效，请检查旧文件是否也写了这一项。命令行使用完整属性名时优先级更高，例如 `--app.openviking.enabled=true`。若要单独指定私有文件，可把 CARE_PRIVATE_CONFIG 设为本地文件 URI，例如 `file:/D:/secure/legacy-local.yml`。文件缺失时仍会加载主配置，不能据此判断鉴权已通过。

新环境可仅注入环境变量，或参考 [私有配置模板](../config/legacy.example.yml) 只保存凭据。不要用模板覆盖已有私有文件。账号密码、主密钥和四项服务凭据都不打入 JAR。

## 换机启动

沿用现有私有配置时请单独安全迁移 config/legacy-local.yml。也可以只迁移 JAR 并在新机器上注入所需环境变量。若目标数据库已有个人凭据，必须使用加密这些凭据的原主密钥。同机调试脚本会尝试读取 config/vault-local.key，生产应单独注入 CARE_MASTER_KEY。未设置的登录密码会交互询问，空值禁用对应账号。

| 旧配置默认地址 | 用途 |
| --- | --- |
| 192.168.56.10:5432/complaint_assistant | PostgreSQL 的 care schema |
| 127.0.0.1:16379 | Redis |
| http://127.0.0.1:18080/api/v1 | WeKnora |
| http://127.0.0.1:1933 | OpenViking |

```powershell
./tools/start-remote.ps1 -CheckOnly
./tools/start-remote.ps1 -EnableMemory
```

第一条只检查启动参数和默认私有文件是否存在，不校验凭据或连通性。第二条保留原有端口和凭据，显式启用 OpenViking。回环地址要求换机后具备相同本地转发。如果四个服务全部直接监听同一虚拟机地址，可在第二条加 `-VmHost 虚拟机IP`。不传该参数就不会统一改地址。直接运行也可以使用 `java -jar data/aftersales-agent.jar --spring.profiles.active=remote`，此时自行注入账号密码，记忆开关使用原设置。不要在 local 和 remote 同时启用时运行。环境恢复后验证数据库迁移、Redis 临时工作区、知识来源、L0/L1 生成、索引延迟、L2 正文权限和供应商账单。

## 蓝昊流程桥接

现有业务办理平台还没有售后模板。本工程实现的是以下建议契约的客户端，未修改 lh-web-newfront，也未向其发起请求。对端需要提供服务身份适配层，不能用浏览器登录态代替。

设置 CARE_WORKFLOW_URL 为完整实例集合 URL，例如 https://workflow.example.invalid/internal/workflows/instances，末尾无斜杠。CARE_WORKFLOW_TOKEN 以 Bearer 方式由服务端发送。未配置地址时使用本地主管审核。配置地址后新申请走外部审批，连接失败不允许绕回本地批准。

1. 按任务 ID 请求 GET {URL}/by-business-key/{jobId}。查到实例即对账，超时、401 和 5xx 都不创建。
2. 首次明确返回 404 才 POST {URL}，请求头 Idempotency-Key 与 businessKey 一致。对端必须提供原子幂等，且可凭 businessId 经受控接口获取所需业务资料。
3. POST 示例

```json
{"businessKey":"任务 UUID","businessId":"AS-示例-退款","processKey":"aftersales_review"}
```

退款、换货及费用复核共用 aftersales_review，投诉升级使用 complaint_escalation。流程侧根据业务 ID 查证、分支，独立完成审批人授权。

4. GET 和 POST 成功时均返回相同结构

```json
{"businessKey":"任务 UUID","instanceId":"WF-001","status":"PENDING"}
```

允许 PENDING、APPROVED、REJECTED。已记录的实例 ID 不可改变。轮询间隔 60 秒。批准退款后仍需财务核对。未知结果按退避重试，达到五次失败转 DEAD，主管核查对端后点击对账重试。不能用直接修改表或重新生成业务键替代对账。

## 运维与回滚

- GET /actuator/health 检查可用性。HTTP 返回 X-Trace-Id，业务时间线和运行追踪可关联。不要将含客户原文的会话表导出到普通日志。
- 重启前停止旧 JVM，保留数据库文件与配套密钥。正在执行的模型请求标记为中断，用量不明标 UNKNOWN。工作流依靠持久化租约恢复。远端恢复先核查流程状态再放开写请求。
- 版本回退使用原 JAR 副本和兼容数据库备份。数据库变更另增迁移，禁止修改已运行的 Flyway 文件。正式发布前需完成身份系统、TLS、密钥托管、审计留存、数据脱敏、限流和备份恢复演练。

## 采集与排查

运行追踪通过运行编号查询 conversation_turn、run_step 及 invocation。HTTP 的 X-Trace-Id 可用于关联本地日志和 case_event。SSE 的 HTTP 状态表示连接是否建立，最终失败以 failure 事件和运行状态为准。工作流异步追踪用 job.id 关联业务事件。

当前 JAR 引入 [OpenTelemetry Java API](https://opentelemetry.io/docs/languages/java/api/)。需要导出时，按[官方 Java Agent 说明](https://opentelemetry.io/docs/zero-code/java/agent/getting-started/)为 JVM 增加 -javaagent 参数并配置 OTEL_SERVICE_NAME、OTEL_EXPORTER_OTLP_ENDPOINT 和协议。采集器不可用时仍可查本地运行表。验证时核对 care.conversation、care.harness、care.workflow.node 三类跨度，不开启请求正文、SQL 参数或敏感请求头采集。未部署外部采集器。

当前为单实例。发布快照由数据库提供，每次把指定版本的 Skill 放入隔离工作区。若扩为多实例，需要共享身份会话、统一主密钥、验证 Redis 路径与有效期，并将启动时回收 RUNNING 的策略更换为按实例心跳和租约回收，避免把其他实例在途的推理误判为中断。
