# LangAgent 技术问答记录

## 日期：2026-04-11

---

## 一、流式对话接口完整执行流程

### 1.1 接口路径
`GET /agent/chat/stream`

### 1.2 完整流程链路

**前端请求发起**
Vue ChatInterface.vue 组件通过 fetch 发起 SSE 请求，携带 message 参数和 threadId 参数

**Controller 参数处理**
AgentChatController.chatStream() 方法接收请求
对 threadId 进行空值判断，未传则默认使用 "default"
生成 UUID 作为 messageId
构建 RunnableConfig 配置对象

**ReactAgent ReAct 循环启动**
调用 condimentAssistant.streamMessages(message, config)
进入推理-行动-观察的迭代循环

**Hook 链执行（BEFORE_MODEL 阶段）**

第一步，MessageTrimmingHook 消息修剪
消息数超过 20 条时保留 SystemMessage 和最近 20 条

第二步，SummarizationHook 摘要压缩
Token 超过 4000 时用 ChatModel 生成摘要
保留最近 10 条消息

第三步，ModelCallLimitHook 循环次数限制
检查模型调用次数是否已达上限
当前配置为 15 次

**ModelInterceptor 链执行**

第一步，GuardrailModelInterceptor 输入安全校验
扫描消息中的 URL，验证格式合法性
无效 URL 抛出 IllegalArgumentException

第二步，ModelLoggingInterceptor 全链路日志
记录系统提示词、用户消息、上下文消息数
调用 ChatModel 后记录模型回复、响应时间、Token 消耗

**ChatModel 模型调用**
通过 DashScope API 调用通义千问 qwen-plus 模型
模型进行推理并决定是否调用工具

**工具执行分支**

如果模型返回包含 ToolCall：
1. DataPermissionToolInterceptor 进行数据权限校验（当前为透传）
2. 执行 KnowledgeBaseTool.searchKnowledgeBase()
3. 对 SimpleVectorStore 做相似度搜索，topK=2，阈值 0.45
4. 返回匹配文档片段，带来源标注
5. 将工具结果作为 Observation 追加到消息历史
6. 回到 ReAct 循环继续推理

如果模型返回纯文本回复：
进入响应流式处理阶段

**响应流式处理**

过滤只保留 AssistantMessage 类型的消息
调用 getText() 提取文本内容
过滤 null 和空字符串
包装为 ServerSentEvent 对象
通过 SSE 协议逐条推送至前端

**前端渲染**
Vue 前端使用 ReadableStream 读取响应
解析 SSE data 行内容
逐片段追加到 assistant 消息
使用 marked 渲染 Markdown
使用 DOMPurify 进行 XSS 消毒
自动滚动到最新消息

### 1.3 关键组件说明

| 组件 | 文件路径 | 职责 |
|------|---------|------|
| Vue 前端 | ui/src/components/ChatInterface.vue | 发起 SSE 请求，逐块读取响应，Markdown 渲染 |
| Controller | src/main/java/com/alang/langagent/controller/AgentChatController.java | 参数校验，构建配置，Flux 管道处理 |
| Agent 配置 | src/main/java/com/alang/langagent/config/AgentConfiguration.java | 定义 ReactAgent，注册 Hook、Interceptor、Tool |
| 知识库工具 | src/main/java/com/alang/langagent/agent/tool/KnowledgeBaseTool.java | 向量库检索工具 |
| 消息修剪 | src/main/java/com/alang/langagent/agent/hook/MessageTrimmingHook.java | 限制消息数量 |
| 安全拦截器 | src/main/java/com/alang/langagent/agent/interceptor/GuardrailModelInterceptor.java | URL 格式校验 |
| 日志拦截器 | src/main/java/com/alang/langagent/agent/interceptor/ModelLoggingInterceptor.java | 请求响应日志记录 |

### 1.4 设计要点

上下文持久化在流式接口中已注释，当前流式模式不保存对话上下文到 Redis
MemorySaver 按 threadId 维护对话历史，存储在内存中，服务重启后丢失
ReAct 循环中模型可能多次调用工具，每轮都经过 Hook 和 Interceptor 全链路

---

## 二、ModelCallLimitHook 循环次数安全阀

### 2.1 配置位置

文件：src/main/java/com/alang/langagent/config/AgentConfiguration.java

```java
@Bean
public ModelCallLimitHook modelCallLimitHook() {
    return ModelCallLimitHook.builder().runLimit(15).build();
}
```

其中 runLimit(15) 就是循环次数安全阀，表示单次请求内最多调用模型 15 次

### 2.2 框架执行逻辑

框架来自 spring-ai-alibaba-agent-framework jar 中的 ModelCallLimitHook 类

该 Hook 有两个关键方法：

beforeModel 方法在每次调用模型之前执行
读取 RunnableConfig.context 中的计数器
判断是否超限
若超限，根据 exitBehavior 决定跳到结束节点或抛出异常

afterModel 方法在每次调用模型之后执行
将计数器加 1
写回 RunnableConfig.context

超限时的行为由 ExitBehavior 枚举决定：

END：静默跳到结束节点，不抛异常，已有消息正常返回
ERROR：抛出 ModelCallLimitExceededException，流进入 onErrorResume

当前代码未指定 exitBehavior，默认走 END 模式，超限后安静终止

### 2.3 可配置参数

Builder 提供 3 个可配置参数：

runLimit 控制单次请求的模型调用总次数上限，当前设置为 15
threadLimit 控制同一 threadId 的累计调用次数上限，当前未设置
exitBehavior 控制超限后的退出行为，可选 END 或 ERROR，当前未设置

### 2.4 修改示例

修改 AgentConfiguration.java 中的 modelCallLimitHook 方法即可：

改为 10 次安全阀：

```java
return ModelCallLimitHook.builder().runLimit(10).build();
```

改为 20 次并指定超限时抛异常：

```java
return ModelCallLimitHook.builder()
        .runLimit(20)
        .exitBehavior(ModelCallLimitHook.ExitBehavior.ERROR)
        .build();
```

同时限制单次请求和同一线程累计调用：

```java
return ModelCallLimitHook.builder()
        .runLimit(10)
        .threadLimit(50)
        .exitBehavior(ModelCallLimitHook.ExitBehavior.END)
        .build();
```

### 2.5 参数建议

runLimit 简单问答建议 5 到 10 次，复杂多工具场景建议 15 到 20 次
threadLimit 如需防止单个会话消耗过多 Token，可设置 100 到 200
exitBehavior 生产环境建议明确指定 END 或 ERROR

---

## 三、Tool 工具类加载方式分析

### 3.1 当前加载方式

文件：src/main/java/com/alang/langagent/config/AgentConfiguration.java

```java
.tools(ToolCallbacks.from(knowledgeBaseTool))
```

项目当前使用全量加载方式，不是渐进式加载

### 3.2 加载过程详解

ToolCallbacks.from 在 Bean 创建时立即执行
通过反射扫描 @Tool 注解方法
生成 MethodToolCallback 对象

该对象同时持有元数据和执行逻辑：

toolDefinition.name 工具名称，属于元数据
toolDefinition.description 工具描述，属于元数据
toolDefinition.inputSchema 参数 JSON Schema，属于元数据
toolObject KnowledgeBaseTool 完整实例，含 ragDocumentReader 依赖，属于执行逻辑
toolMethod 反射 Method 对象，指向 searchKnowledgeBase 方法，属于执行逻辑
toolCallResultConverter 结果转换器，属于执行逻辑

不存在只加载元数据而延迟加载执行逻辑的分离机制
元数据和执行逻辑被绑定在同一个 MethodToolCallback 对象中
在 Spring 容器初始化 condimentAssistant Bean 时一并创建

### 3.3 框架支持的渐进式加载

框架 Builder 中有 toolNames 和 resolver 字段，可用于延迟解析：

```java
.toolNames("searchKnowledgeBase")
.resolver(toolCallbackResolver)
```

对比两种方式：

当前用法即全量加载，启动时创建完整对象，运行时直接从列表取，启动即占用内存
延迟方式即 toolNames 加 resolver，启动时只注册名称字符串，运行时通过 ToolCallbackResolver 从 Spring 容器查找，按需加载

### 3.4 适用场景

当前项目只有 1 个工具，两种方式差别可忽略
当工具数量增多，如接入 OMS、SFA、TPM、ERP 等多个 MCP 工具后
再考虑切换为 toolNames 加 resolver 模式更有意义

---

## 四、渐进式加载与 Token 消耗的关系

### 4.1 结论

toolNames 加 resolver 的延迟加载方式不会节省 Token

### 4.2 原因分析

Token 消耗取决于每次发给大模型的内容量
在 Function Calling 机制下，模型必须看到所有可用工具的描述才能决定调用哪个

每次模型调用的请求体中包含：
messages 数组，包含 SystemMessage、UserMessage 和历史消息
tools 数组，包含所有工具的 name、description 和 inputSchema

tools 数组这部分消耗 Token

无论用全量加载还是延迟加载方式，tools 数组里的内容都是一样的
因为模型需要完整信息才能做出正确的调用决策

### 4.3 对比总结

全量加载与延迟加载在 Token 消耗上完全相同
差异仅在于启动时内存占用和初始化时间
延迟加载解决的是内存问题，不是 Token 问题

### 4.4 真正能节省 Token 的方式

如果需要减少 Token 消耗，需要动态工具选择机制
根据用户问题只发送相关工具的描述给模型

可选方案：

多 Agent 拆分
不同 Agent 绑定不同工具子集，按问题路由
使用 StateGraph 和多 ReactAgent 实现

ToolSelectionInterceptor
在拦截器中按条件过滤工具
框架内置 ToolSelectionInterceptor 支持

手动工具路由
Controller 层根据意图选择不同 Agent
自行实现路由逻辑

当前只有 1 个工具 KnowledgeBaseTool，Token 开销很低，无需优化
等接入多个工具后，再考虑动态工具选择才有实际意义

---

## 五、关键技术点总结

### 5.1 架构层次

接入层：Vue 前端通过 SSE 协议发起流式请求
编排层：ReactAgent 执行 ReAct 循环
上下文工程层：SummarizationHook 和 MessageTrimmingHook 管理上下文
安全决策层：GuardrailModelInterceptor 和 DataPermissionToolInterceptor
工具层：KnowledgeBaseTool 通过 RAG 检索知识库

### 5.2 核心机制

流式响应：通过 Flux 和 SSE 实现逐字输出
会话记忆：MemorySaver 按 threadId 维护对话历史
上下文管理：消息修剪、摘要压缩、调用次数限制三级梯度
安全防护：URL 格式校验、数据权限拦截
日志追踪：请求、响应、Token 消耗全链路记录

### 5.3 配置要点

AgentConfiguration 定义 Agent Bean，注册 Hook、Interceptor、Tool
AgentChatController 处理 HTTP 请求，构建 Flux 管道
VectorStoreInitializer 在应用启动时自动初始化向量库
各组件通过 Spring 依赖注入协作
