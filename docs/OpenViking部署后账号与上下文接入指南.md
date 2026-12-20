# OpenViking 部署后账号与上下文接入指南

运维人员部署好 OpenViking 后，先确认实例、账号和用户，再把普通用户的访问密钥交给售后应用。当前实例为 0.5.6，已复用 `quality-lab` 账号和 `investigator` 用户。应用目录为 `viking://user/investigator/resources/aftersales-agent/`。无需再创建同名用户，也不要为检查连通性轮换共享密钥。

## 1. 打开管理入口

| 要核对的内容 | 当前虚拟机的做法 |
| --- | --- |
| Studio | 打开 [本机转发的 Studio](http://127.0.0.1:1933/studio/)。根地址会跳转到 Studio，诊断接口见[本机 API 文档](http://127.0.0.1:1933/docs)。 |
| 服务地址 | Windows 通过 VirtualBox 转发访问 `http://127.0.0.1:1933`。如果应用部署在另一台机器，必须重新确认回环地址的指向。跨机器连接应通过可信私网和加密入口。 |
| 认证 | 当前服务使用 API Key。连接服务时填写服务地址和对应身份的 Key，在顶部检查账号与用户。该实例不需要用 WeKnora 邮箱密码登录。虚拟机系统账号仅用于运维。 |
| ROOT | 首次部署由运维设置并托管 `server.root_api_key`。本机容器内为 `/app/.openviking/ov.conf`，宿主机映射目录为 `/home/agent/openviking/runtime`。只让授权运维读取。无统一默认密码。 |
| ADMIN | 负责本账号用户、权限和密钥。初始化时指定管理员用户。 |
| USER | 售后应用使用普通用户身份和对应的 Key。仅向应用提供这一把 Key，禁止将 ROOT 或管理员密钥配置到业务系统。 |

可参考[官方多租户示例](https://github.com/volcengine/OpenViking/blob/v0.5.6/examples/multi_tenant/README.md)。不同版本的 Studio 菜单可能不同，以下路径以当前服务的 [OpenAPI 清单](http://127.0.0.1:1933/openapi.json) 为准。示例全部省略凭据。

## 2. 空实例首次建立账号、用户和密钥

所有请求以服务根地址为起点。管理端在受控终端通过 `X-API-Key` 传入当前操作者的密钥，JSON 请求使用 `Content-Type: application/json`。不要把真实 Key 粘贴进脚本、命令历史、截图、工单或日志。

1. 先检查 `GET /health`，再用 ROOT 执行 `GET /api/v1/admin/accounts`。应在创建前查重。健康响应只说明服务可接收请求。
2. 仅当账号不存在时，ROOT 调用 `POST /api/v1/admin/accounts`。以下管理员名是新实例的示例，不代表当前实例已有该用户名。

```json
{"account_id":"quality-lab","admin_user_id":"aftersales-admin"}
```

3. 由授权人员接收创建结果中的管理员凭据，单独保存在受控密钥库。用本账号 ADMIN 或 ROOT 查询 `GET /api/v1/admin/accounts/quality-lab/users`，确认业务用户是否存在。
4. 仅缺少用户时，调用 `POST /api/v1/admin/accounts/quality-lab/users`，请求如下。把返回的用户密钥交付给部署人员，并记录所属账号、用户和轮换责任人。

```json
{"user_id":"investigator","role":"user"}
```

5. 已有用户的 Key 应从已有的安全存储获得。`POST /api/v1/admin/accounts/quality-lab/users/investigator/key` 会重新签发密钥。调用前列出所有使用该身份的服务并约定切换窗口。同步更新应用和 Studio，再逐个执行身份和读取测试。仅回退应用程序无法恢复失效的旧 Key。
6. 切换到普通用户 Key，调用 `GET /api/v1/system/status`，检查初始化状态、账号与用户。当前实例未带 Key 实测返回 401，使用现有凭据可以访问。不要为了绕过 403 而换成 ROOT。
7. 按租户选择目录。如果将来多个项目需要独立授权，建议分配专用用户，并在完成归档迁移和检索验收后再切换。当前同一用户下的不同目录只提供命名隔离，持有该用户 Key 的其他调用方可能仍有访问权限。

## 3. 将用户接入售后工作台

项目的公共默认值见 [application.yml](../src/main/resources/application.yml)。本机运行时读取 `config/aftersales-agent-local/remote/application.yml`，这个私有文件不提交。换机可参考[模板](../config/application.example.yml)。本段给出等价的属性示例，不能直接覆盖现有私有文件。

```yaml
app:
  openviking:
    enabled: true
    base-url: http://127.0.0.1:1933
    account: quality-lab
    user: investigator
    namespace: aftersales-agent
    api-key: "${OPENVIKING_API_KEY}"
    timeout: 12s
```

从项目根目录运行 `./tools/start-remote.ps1 -CheckOnly` 检查参数，再用 `./tools/start-remote.ps1 -EnableMemory` 启动。此环境保留两个回环转发，不传 `-VmHost`。应用同时传递 `X-API-Key`、`X-OpenViking-Account` 和 `X-OpenViking-User`。账号、用户和设备归属均由服务端校验或配置，前端不能指定目录。

## 4. 什么内容会保存，怎样验证

```mermaid
sequenceDiagram
    participant A as 主管
    participant S as 售后服务
    participant P as after_sales
    participant V as OpenViking
    A->>S: 对已完成申请发起归档
    S->>P: 查设备、版本和事件时间线
    S->>V: 创建项目及设备目录，按确定的文件名写入
    S->>V: 回读 L2 正文并核对内容
    S->>P: 按原版本标记归档
    V->>V: 异步生成摘要、概览和索引
    S->>V: 下次同设备咨询时读取 L0 并定向搜索
    V-->>S: 返回候选 URI
    S->>V: 校验用户、设备、文件名后读取 L1 与 L2
```

- **业务会话**保存在 PostgreSQL 的 `conversation_turn`，按用户和会话恢复。Redis 用于 AgentScope 工作区。应用不会默认把全部聊天记录送进长期记忆。
- **归档**由[主管归档服务](../src/main/java/com/aftersales/care/memory/extraction/MemoryArchiver.java)检查结案状态与已核实设备，使用申请编号和版本生成稳定的 UUID 文件名，正文限事项类型、操作和时间。用户原话、附件、手机号和密钥不应进入长期记忆。
- **写入**由[OpenViking 客户端](../src/main/java/com/aftersales/care/infrastructure/openviking/OpenVikingMemory.java)调用 `POST /api/v1/fs/mkdir` 和 `POST /api/v1/content/batch-write`。使用 `mode=upsert`、`wait=false`、`defer_processing=false`。同版本重试沿用相同 URI，检查冲突并回读全文。若申请版本已经变化，必须人工核对，远端与数据库之间没有分布式事务。
- **查询**适用于已启用记忆、有授权设备且诉求不只是查进度的售后模型请求。读取 `GET /api/v1/content/abstract` 获取 L0。在指定设备目录调用 `POST /api/v1/search/find`，限制 `level=2`、`limit=5`。首条符合完整目录及 UUID 文件名的命中才会触发 `GET /api/v1/content/overview` 和 `GET /api/v1/content/read`。每层进入模型前最多保留 1,200 个字符。
- **真实检查**在 Studio 的文件系统选择 `quality-lab / investigator`，进入 `resources/aftersales-agent/LH-001`。联调文件 `6a29a798-aafe-46e3-bd11-294f8fcd1801.md` 标有模拟性质，可用“折弯中心间歇停机”检查召回。它只用于联调，不代表已有实际维修或已审批的客户结案。正式接入前移除样例或切换独立生产命名空间。

### 此次联调结果

同一份 172 字符的仿真原文经批写、完整回读、定向搜索后，实际 Java 客户端成功取得 L0、L1 和 L2。首次搜索命中目标文件，观察分数约 0.847。摘要与概览最初只有标题或未就绪提示。对该设备目录调用以下接口后，任务报告重建 3 条记录，失败 0 条，耗时约 422 秒。重新读取取得 248 字符摘要和 956 字符概览。再次用同一内容和文件名归档，服务跳过重复的语义处理和向量计算。没有利用数据库直接标记客户申请为已归档。

仅当目录长时间没有可用摘要，且已确认模型可用时，授权运维人员可申请定向重建。调用 `POST /api/v1/content/reindex`，保存返回的任务编号，等任务完成后核对具体内容。不要在每次归档时强制重建。

```json
{"uri":"viking://user/investigator/resources/aftersales-agent/LH-001","mode":"semantic_and_vectors","force":true,"recursive":true,"wait":false}
```

## 5. 排障和回退

| 现象 | 处置 |
| --- | --- |
| 401 或 403 | 核对服务地址、用户 Key、账号和授权范围，切勿把密钥原文发到浏览器或日志。 |
| 目录只有标题或显示 `Directory overview is not ready` | 新版本客户端过滤占位内容。先检查 L2，再查 `GET /api/v1/tasks/{task_id}` 和模型日志。文件可读与语义索引完成是两个验收项。 |
| 搜索无结果 | 核对规范路径、设备权限、嵌入模型和索引状态。必要时只对目标设备目录重建索引，不得在全用户根目录批量重建。 |
| 模型超时 | 用 `ollama ps`、`free -m` 和服务端任务状态区分冷启动、模型切换和长生成。此次虚拟机由 8 GB 调整为 16 GB，Ollama 同时加载模型上限调至 2。OpenViking 限制摘要输出 768 Token、超时 240 秒、重试参数为 1，保留原模型。 |
| 需要停用 | 显式设置 `--app.openviking.enabled=false` 并重启售后应用，不删除远端资源。已保存会话仍在数据库。 |
| 回退服务参数 | 运维备份位于虚拟机 `/root/aftersales-agent-backup-20261220/`，限制访问。核对现行配置没有更新后恢复 `ov.conf`，去掉此次新增的 `/etc/systemd/system/ollama.service.d/aftersales-agent.conf`，重新加载 systemd 并在维护窗口重启对应服务。回退虚拟机内存另需正常关机。 |
