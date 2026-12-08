# A2A 服务端

Meowclaw 可以将现有智能体通过 **Agent2Agent（A2A）v1.0** 协议开放给其他 Agent、工作流或 harness 系统。协议处理基于官方 `a2a-java` SDK 和 Spring MVC 集成，不需要调用方了解 Meowclaw 私有 API。

## 首版能力

- A2A v1.0，JSON-RPC 2.0 与 SSE。
- 每个智能体独立的 AgentCard 和 JSON-RPC 地址。
- 一个全局 API Key 鉴权所有智能体及任务。
- 文本 `message/send` 与 `message/stream`。
- `tasks/get`、`tasks/list`、`tasks/cancel`、`tasks/resubscribe`。
- 同一 `contextId` 的多轮对话复用 Meowclaw 会话历史。
- Task 数据持久化，服务重启后仍可查询。
- A2A 会话与定时任务一样使用“无限制模式”无人值守执行，不触发人工审批。

首版不支持 REST、gRPC、A2A v0.3、Push Notification、Extended AgentCard、文件及结构化数据 Part。非文本输入会返回标准内容类型不支持错误。原始思考内容、系统提示词、模型密钥和工具原始参数不会通过 AgentCard 或 Artifact 暴露。

## 开启服务

进入“系统配置 → A2A 服务”：

1. 配置“外部访问地址”。该地址必须是外部客户端能够访问的 HTTP(S) 基础地址，例如 `https://agents.example.com`，不要附带 AgentCard 或 RPC 路径。
2. 点击“生成密钥”。完整 Key 只在生成或重置时展示一次，请立即复制并妥善保存。
3. 开启“启用 A2A 服务”。
4. 在智能体接入地址列表中复制目标智能体的 **AgentCard URL** 和 **JSON-RPC URL**。

服务默认关闭，未生成 Key 时不能开启。关闭后不再接受新的 AgentCard 或 RPC 请求，已经运行的任务会继续完成。重置 Key 后旧 Key 立即失效；撤销 Key 会同时关闭 A2A 服务。

## 地址与鉴权

假设智能体 ID 为 `42`，外部基础地址为 `https://agents.example.com`：

```text
AgentCard：
GET https://agents.example.com/.well-known/42/agent-card.json

JSON-RPC：
POST https://agents.example.com/a2a/agents/42
```

AgentCard 与 JSON-RPC 请求都需要请求头：

```http
X-API-Key: mca2a_你的完整密钥
```

外部客户端应使用系统配置页提供的**完整 AgentCard URL**，不要只填写 Meowclaw 首页地址。starter 默认的根 AgentCard 和根 RPC 地址不会对外开放。

## 使用官方 A2A CLI

安装[官方 A2A CLI](https://a2aproject.github.io/a2a-cli/) 后：

```bash
export A2A_CARD="https://agents.example.com/.well-known/42/agent-card.json"
export A2A_KEY="mca2a_你的完整密钥"

# 获取卡片
a2a card get -a "$A2A_CARD" --svc-param "X-API-Key=$A2A_KEY"

# 非流式消息
a2a send -a "$A2A_CARD" --svc-param "X-API-Key=$A2A_KEY" "请分析这个项目"

# SSE 流式消息
a2a send -a "$A2A_CARD" --svc-param "X-API-Key=$A2A_KEY" --stream "请分析这个项目"
```

同一个请求头会用于 AgentCard 和后续 RPC。其他标准客户端应使用卡片中声明的 `APIKeySecurityScheme` 和 `supportedInterfaces`。

## Context、Task 与多轮对话

- `agentId`：由 RPC URL 选择智能体，不需要额外的私有请求字段。
- `contextId`：映射为一个 Meowclaw Conversation。相同 Context 的后续消息会复用聊天历史、记忆和上下文压缩能力。
- `taskId`：由服务端生成，对应一次任务执行。客户端发起新任务时不要预填不存在的 taskId。
- 已完成的 Task 不能继续发送消息；多轮交互应使用**相同 contextId、由服务端生成的新 taskId**。
- 同一个 Context 同时只允许一个活跃任务。网页聊天和 A2A 共用 Conversation 时，也受现有单会话单执行限制。
- 客户端断开 SSE 不会取消任务，可通过 `tasks/resubscribe` 或 `tasks/get` 继续获取结果。
- `tasks/cancel` 使用与网页停止相同的协作式停止语义，当前 LLM 输出或工具调用结束后尽快停止。

A2A 创建的 Conversation 会显示在 Meowclaw 会话列表中，便于查看事件和执行历史。

## 无人值守执行策略

A2A 是无人值守的外部协议通道。每次 A2A 任务执行前，对应 Conversation 都会显式绑定 Meowclaw 内置的“无限制模式”，效果与定时任务相同：

- 智能体已启用的内置工具和 MCP 工具直接执行，不进入人工审批。
- 子智能体继承根会话策略，也不会触发审批。
- 即使有人在网页中临时修改了该 A2A 会话的护栏策略，下一次 A2A 任务也会恢复无限制模式。
- `AUTH_REQUIRED` 的协议映射作为防御性兼容代码保留，但默认 A2A 策略下不会触发。

这意味着 **A2A API Key 等价于智能体已启用工具的执行权限**，包括 Shell、文件写入等高风险能力。请仅在受信任网络中开放，并严格保管 Key。

A2A 客户端不应通过普通文本消息伪造审批指令。

## 持久化与重启

Task 快照使用 SDK 格式保存在 Meowclaw 数据库中，因此重启后仍可查询和分页列出。事件队列、活跃 SSE 连接及正在执行的 Agent 不会跨进程恢复；重启前未进入终态的 Task 会被标记为 `TASK_STATE_FAILED`，原因表明服务重启导致中断，不会伪装成仍在运行或自动续跑。

首版面向单实例部署，不表示支持多实例负载均衡。

## 网络与生产安全

当前默认监听地址是 `127.0.0.1`，仅供本机调用。外部系统接入时需要显式调整 Spring Boot 监听地址，例如：

```bash
export SERVER_ADDRESS=0.0.0.0
export SERVER_PORT=8080
```

也可以使用受控反向代理，但“外部访问地址”必须配置为代理后的公共地址。生产环境应使用 HTTPS，并通过网络策略限制可访问 A2A 端点的客户端。API Key 赋予所有智能体及全部 Task 的访问权限，不应写入源码、日志或公开客户端仓库。
