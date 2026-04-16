# 调味品行业 AI 智能助手技术设计方案（V3.0 Spring AI Alibaba 企业工程版）

## 一、修订说明

- **框架选型确定**：正式采用 **Spring AI Alibaba**（v1.1.2.x）作为 Agent 编排框架，替代 V2.0 中"Java + Python gRPC 混合"的方案，实现纯 Java 技术栈闭环。
- **核心设计融合**：将 Claude Code 架构分析中的 **ReAct Loop**、**流式并行工具执行**、**多级上下文压缩**、**多层安全决策链** 映射到 Spring AI Alibaba 的 ReactAgent、Graph 引擎、Hook/Interceptor 体系。
- **目标读者**：后端架构师、Java 开发工程师。方案包含可落地的代码结构、依赖配置与核心类设计。

---

## 二、系统总体架构

### 2.1 架构分层

```
┌──────────────────────────────────────────────────────────────────────┐
│                          接入层 (Gateway)                            │
│  WebSocket (语音/实时) │ HTTP REST (标准请求) │ SSE (流式推送)        │
├──────────────────────────────────────────────────────────────────────┤
│                     Agent 编排层 (Orchestration)                     │
│  ReactAgent (单Agent ReAct闭环)                                     │
│  SequentialAgent / ParallelAgent / LoopAgent (多Agent协作)           │
│  StateGraph (自定义DAG工作流)                                        │
├──────────────────────────────────────────────────────────────────────┤
│                  上下文工程层 (Context Engineering)                   │
│  SummarizationHook (消息压缩) │ MessageTrimmingHook (消息修剪)       │
│  MemorySaver / RedisSaver (短期/长期记忆)                            │
├──────────────────────────────────────────────────────────────────────┤
│                    安全决策层 (Security Pipeline)                     │
│  ModelInterceptor (Guardrail) │ ToolInterceptor (权限/审计)         │
│  HumanInTheLoopHook (高危操作人工审批)                               │
├──────────────────────────────────────────────────────────────────────┤
│                 工具 & 数据层 (Tool / MCP / Data)                    │
│  MCP Server (SFA/OMS/ERP/TPM)  │ @Tool 本地工具                     │
│  Nacos 注册发现 + 负载均衡  │ Spring Data JPA/MyBatis               │
├──────────────────────────────────────────────────────────────────────┤
│                    基础设施层 (Infrastructure)                        │
│  Spring Boot 3.5  │  Redis  │  PostgreSQL  │  Nacos  │  Docker/K8s │
└──────────────────────────────────────────────────────────────────────┘
```

### 2.2 设计哲学

> **单 Agent 极效闭环为基座，Graph 工作流支撑多 Agent 协作。**

- **默认模式**：单个 `ReactAgent` 执行 ReAct 循环（推理 → 行动 → 观察 → 迭代），覆盖 80% 的日常问答与数据查询场景。
- **协作模式**：当任务涉及跨系统（如同时查询 OMS 库存 + SFA 销量 + TPM 促销预算），通过 `StateGraph` 将多个专职 `ReactAgent` 编排为 DAG 工作流，支持并行执行与条件路由。

---

## 三、Maven 依赖配置

```xml
<!-- Spring AI Alibaba Agent Framework -->
<dependency>
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-agent-framework</artifactId>
    <version>1.1.2.2</version>
</dependency>

<!-- DashScope 模型适配（通义千问系列） -->
<dependency>
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-starter-dashscope</artifactId>
    <version>1.1.2.2</version>
</dependency>

<!-- MCP 协议支持 -->
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-mcp-client-spring-boot-starter</artifactId>
</dependency>

<!-- Nacos MCP 注册发现（企业级分布式部署） -->
<dependency>
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-mcp-nacos-client</artifactId>
    <version>1.1.2.2</version>
</dependency>

<!-- 状态持久化 - Redis -->
<dependency>
    <groupId>com.alibaba.cloud.ai</groupId>
    <artifactId>spring-ai-alibaba-graph-checkpoint-redis</artifactId>
    <version>1.1.2.2</version>
</dependency>
```

---

## 四、核心模块详细设计

### 4.1 Agent 核心：ReactAgent 配置

#### 4.1.1 模型配置

```yaml
# application.yml
spring:
  ai:
    dashscope:
      api-key: ${AI_DASHSCOPE_API_KEY}
      chat:
        options:
          model: qwen-max
          temperature: 0.3
          max-tokens: 4096
          top-p: 0.85
```

#### 4.1.2 主 Agent 定义

```java
@Configuration
@RequiredArgsConstructor
public class AgentConfiguration {

    private final ChatModel chatModel;
    private final List<ToolCallback> businessTools;

    @Bean
    public ReactAgent condimentAssistant(
            RedisSaver redisSaver,
            DataPermissionInterceptor dataPermissionInterceptor,
            GuardrailInterceptor guardrailInterceptor,
            SummarizationHook summarizationHook,
            ModelCallLimitHook modelCallLimitHook) {

        String instruction = """
            你是调味品行业的 AI 智能助手，服务于公司的销售管理团队。
            你可以查询 OMS（订单管理）、SFA（销售自动化）、TPM（促销管理）、ERP 系统的数据。
            回答时遵循以下原则：
            1. 数据驱动：优先使用工具查询真实数据，不要凭记忆编造数字
            2. 权限感知：你只能查询当前用户有权访问的数据范围
            3. 结构化输出：涉及表格数据时使用 Markdown 表格展示
            4. 主动确认：对修改类操作，先向用户确认再执行
            """;

        return ReactAgent.builder()
                .name("condiment_assistant")
                .model(chatModel)
                .instruction(instruction)
                .tools(businessTools.toArray(ToolCallback[]::new))
                .hooks(summarizationHook, modelCallLimitHook)
                .interceptors(guardrailInterceptor, dataPermissionInterceptor)
                .saver(redisSaver)
                .build();
    }

    @Bean
    public ModelCallLimitHook modelCallLimitHook() {
        return ModelCallLimitHook.builder()
                .runLimit(15)
                .build();
    }
}
```

### 4.2 工具层：MCP + 本地 @Tool

#### 4.2.1 本地业务工具示例

```java
@Component
public class OmsTools {

    private final OmsService omsService;

    public OmsTools(OmsService omsService) {
        this.omsService = omsService;
    }

    @Tool(description = "查询指定区域的实时库存汇总，返回各SKU的库存量与库龄分布")
    public InventorySummaryVO queryInventory(
            @ToolParam(description = "区域编码，如 SH（上海）、BJ（北京）") String regionCode,
            @ToolParam(description = "产品类目，可选值：酱油、醋、料酒、调味酱") String category) {
        return omsService.getInventorySummary(regionCode, category);
    }

    @Tool(description = "查询指定时间范围内的订单销量统计")
    public SalesStatVO querySales(
            @ToolParam(description = "区域编码") String regionCode,
            @ToolParam(description = "开始日期，格式 yyyy-MM-dd") String startDate,
            @ToolParam(description = "结束日期，格式 yyyy-MM-dd") String endDate) {
        return omsService.getSalesStatistics(regionCode, startDate, endDate);
    }
}
```

#### 4.2.2 MCP 分布式工具注册（通过 Nacos）

存量的 SFA、ERP 等微服务无需改造，通过 **MCP Gateway + Nacos** 统一暴露：

```yaml
# application.yml - MCP Client 配置
spring:
  ai:
    mcp:
      nacos:
        enabled: true
        server-addr: ${NACOS_ADDR:localhost:8848}
        namespace: ai-agent
        service-names:
          - sfa-mcp-server
          - erp-mcp-server
          - tpm-mcp-server
```

架构示意：

```
Agent ─── LoadbalancedMcpClient ─── Nacos ─┬── SFA MCP Server (多实例)
                                            ├── ERP MCP Server (多实例)
                                            └── TPM MCP Server (多实例)
```

- **自动发现**：MCP Server 启动后通过 `NacosMcpRegister` 自动注册工具列表
- **负载均衡**：`LoadbalancedMcpAsyncClient` 支持故障转移与连接池
- **存量接入**：通过 MCP Gateway 代理模式，将现有 HTTP/Dubbo 接口转换为 MCP 工具，无需修改原始服务

### 4.3 上下文工程：3 级梯度压缩策略

对应 V2.0 中借鉴的 5 级策略，在 Spring AI Alibaba 中映射为 **3 级**可落地方案：

| 等级 | 策略 | Spring AI Alibaba 实现 | 触发条件 | 成本 |
|------|------|----------------------|---------|------|
| **L1: Trim** | 消息修剪 | 自定义 `MessagesModelHook`，丢弃最早的非关键消息 | 消息数 > 20 轮 | 零 API 调用 |
| **L2: Summarize** | 摘要压缩 | 内置 `SummarizationHook` | Token 估算 > 4000 | 一次额外 LLM 调用 |
| **L3: Truncate** | 强制截断 | `MessagesModelHook` + 保留最近 N 条 | L2 后仍超限或 API 返回 token 超限错误 | 信息丢失较大 |

#### L1 - 消息修剪 Hook

```java
@HookPositions({HookPosition.BEFORE_MODEL})
public class MessageTrimmingHook extends MessagesModelHook {

    private static final int MAX_MESSAGES = 20;

    @Override
    public String getName() {
        return "message_trimming";
    }

    @Override
    public AgentCommand beforeModel(List<Message> previousMessages, RunnableConfig config) {
        if (previousMessages.size() <= MAX_MESSAGES) {
            return new AgentCommand(previousMessages);
        }
        // 保留 system prompt (第一条) + 最近 MAX_MESSAGES 条
        List<Message> trimmed = new ArrayList<>();
        if (!previousMessages.isEmpty()
                && previousMessages.get(0) instanceof SystemMessage) {
            trimmed.add(previousMessages.get(0));
        }
        int start = Math.max(1, previousMessages.size() - MAX_MESSAGES);
        trimmed.addAll(previousMessages.subList(start, previousMessages.size()));
        return new AgentCommand(trimmed, UpdatePolicy.REPLACE);
    }
}
```

#### L2 - 摘要压缩（内置 SummarizationHook）

```java
@Bean
public SummarizationHook summarizationHook(ChatModel chatModel) {
    return SummarizationHook.builder()
            .model(chatModel)
            .maxTokensBeforeSummary(4000)
            .messagesToKeep(10)
            .build();
}
```

工作原理：当历史消息的 Token 估算超过 `maxTokensBeforeSummary`，Hook 自动调用 LLM 将旧消息压缩为摘要，仅保留最近 `messagesToKeep` 条完整消息。压缩后的摘要通过 `UpdatePolicy.REPLACE` 无感替换到上下文中。

### 4.4 安全决策层：3 层权限拦截

解决销售人员（城市经理 vs 大区经理 vs 总部）数据权限隔离的硬需求。

#### 第一层：ToolInterceptor — 数据权限注入

在工具调用前，根据当前用户身份自动注入数据范围（如强制追加区域过滤条件）。

```java
public class DataPermissionInterceptor extends ToolInterceptor {

    private final UserContextHolder userContextHolder;

    public DataPermissionInterceptor(UserContextHolder userContextHolder) {
        this.userContextHolder = userContextHolder;
    }

    @Override
    public ToolCallResponse interceptToolCall(
            ToolCallRequest request, ToolCallHandler handler) {
        UserContext user = userContextHolder.current();

        // 检查工具调用参数中的区域是否在用户权限范围内
        String toolName = request.getToolName();
        String arguments = request.getToolCall().arguments();

        if (isDataQueryTool(toolName) && !isRegionAuthorized(arguments, user)) {
            return ToolCallResponse.of(
                    request.getToolCallId(),
                    request.getToolName(),
                    "权限不足：您无权查询该区域的数据，您的数据范围为 " + user.getAllowedRegions()
            );
        }

        return handler.call(request);
    }

    @Override
    public String getName() {
        return "DataPermissionInterceptor";
    }

    private boolean isDataQueryTool(String toolName) {
        return toolName.startsWith("query") || toolName.startsWith("get");
    }

    private boolean isRegionAuthorized(String arguments, UserContext user) {
        // 解析参数中的 regionCode，校验是否在用户可访问区域列表内
        // 具体实现根据业务参数格式而定
        return user.getAllowedRegions().stream()
                .anyMatch(arguments::contains);
    }
}
```

#### 第二层：ModelInterceptor — 输入/输出安全护栏

```java
public class GuardrailInterceptor extends ModelInterceptor {

    @Override
    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler handler) {
        // 前置：敏感信息检测
        for (Message msg : request.getMessages()) {
            if (containsPII(msg.getText())) {
                return ModelResponse.of(
                        AssistantMessage.builder()
                                .content("检测到敏感信息（身份证号、手机号等），已拦截。请脱敏后重试。")
                                .build());
            }
        }

        ModelResponse response = handler.call(request);

        // 后置：检查输出合规性（如防止泄露内部系统信息）
        return sanitizeResponse(response);
    }

    @Override
    public String getName() {
        return "GuardrailInterceptor";
    }

    private boolean containsPII(String text) {
        if (text == null) return false;
        return text.matches(".*\\d{17}[\\dXx].*")    // 身份证
                || text.matches(".*1[3-9]\\d{9}.*");   // 手机号
    }

    private ModelResponse sanitizeResponse(ModelResponse response) {
        // 实际实现：过滤SQL语句、内部IP等
        return response;
    }
}
```

#### 第三层：HumanInTheLoopHook — 高危操作人工审批

对于修改类操作（如调整 TPM 促销预算、修改 OMS 订单），强制中断等待人工确认。

```java
@Bean
public HumanInTheLoopHook humanInTheLoopHook() {
    return HumanInTheLoopHook.builder()
            .toolNames("updatePromotionBudget", "cancelOrder", "adjustPrice")
            .build();
}
```

启用后，当 Agent 调用上述工具时，Graph 引擎自动 **暂停执行** 并保存 checkpoint 到 `RedisSaver`。前端收到中断信号后弹出审批弹窗，用户确认后调用恢复接口继续执行。

### 4.5 多 Agent 协作：促销方案生成工作流

当任务复杂度超出单 Agent 能力时（如"基于当前库存，给上海区做一个 8 折促销建议"），拆分为多 Agent 协作的 DAG 工作流。

```java
@Configuration
public class PromotionWorkflowConfig {

    @Bean
    public StateGraph promotionWorkflow(
            ChatModel chatModel,
            ToolCallback queryInventoryTool,
            ToolCallback querySalesTool,
            ToolCallback queryPromotionHistoryTool) throws Exception {

        // 1. 数据采集 Agent（查 OMS 库存）
        ReactAgent inventoryAgent = ReactAgent.builder()
                .name("inventory_collector")
                .model(chatModel)
                .instruction("你负责查询指定区域的实时库存数据。查询条件：{input}")
                .tools(queryInventoryTool)
                .outputKey("inventory_data")
                .build();

        // 2. 销量分析 Agent（查 SFA 历史销量）
        ReactAgent salesAgent = ReactAgent.builder()
                .name("sales_analyst")
                .model(chatModel)
                .instruction("你负责查询指定区域的历史销量趋势。查询条件：{input}")
                .tools(querySalesTool)
                .outputKey("sales_data")
                .build();

        // 3. 方案生成 Agent（综合分析，输出促销建议）
        ReactAgent plannerAgent = ReactAgent.builder()
                .name("promotion_planner")
                .model(chatModel)
                .instruction("""
                    你是促销策略专家。根据以下数据制定促销方案：
                    - 库存数据：{inventory_data}
                    - 销量趋势：{sales_data}
                    输出要求：目标SKU、折扣力度、预计消化库存量、ROI 估算。
                    """)
                .outputKey("promotion_plan")
                .build();

        // 4. 构建 DAG 工作流
        KeyStrategyFactory keyStrategyFactory = () -> {
            Map<String, KeyStrategy> s = new HashMap<>();
            s.put("input", new ReplaceStrategy());
            return s;
        };

        StateGraph workflow = new StateGraph(keyStrategyFactory);

        workflow.addNode(inventoryAgent.name(), inventoryAgent.asNode(true, false));
        workflow.addNode(salesAgent.name(), salesAgent.asNode(true, false));
        workflow.addNode(plannerAgent.name(), plannerAgent.asNode(true, false));

        // 库存查询 和 销量查询 并行执行
        workflow.addEdge(StateGraph.START,
                List.of(inventoryAgent.name(), salesAgent.name()));
        // 两者完成后汇入方案生成
        workflow.addEdge(
                List.of(inventoryAgent.name(), salesAgent.name()),
                plannerAgent.name());
        workflow.addEdge(plannerAgent.name(), StateGraph.END);

        return workflow;
    }
}
```

**执行流程**：

```
用户: "基于当前库存，给上海区做一个8折促销建议"
           │
           ▼
    ┌──────┴──────┐
    │  并行执行    │
    ▼             ▼
 inventory     sales
 _collector    _analyst
 (查OMS库存)   (查SFA销量)
    │             │
    └──────┬──────┘
           ▼
   promotion_planner
   (综合分析，输出方案)
           │
           ▼
      最终促销建议
```

### 4.6 流式响应与前端交互

Agent 的所有输出通过 **SSE（Server-Sent Events）** 流式推送到前端，实现逐字输出效果。

```java
@RestController
@RequestMapping("/agent")
@RequiredArgsConstructor
public class AgentController {

    private final ReactAgent condimentAssistant;

    @GetMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chat(
            @RequestParam String message,
            @RequestParam String threadId) {

        RunnableConfig config = RunnableConfig.builder()
                .threadId(threadId)
                .build();

        return condimentAssistant.stream(message, config)
                .filter(output -> output instanceof StreamingOutput)
                .cast(StreamingOutput.class)
                .filter(so -> so.getOutputType() == OutputType.AGENT_MODEL_STREAMING
                        || so.getOutputType() == OutputType.AGENT_TOOL_FINISHED)
                .map(so -> {
                    String type = so.getOutputType().name();
                    String content = so.message() != null ? so.message().getText() : "";
                    String payload = """
                            {"type":"%s","content":"%s","node":"%s"}"""
                            .formatted(type, escapeJson(content), so.node());
                    return ServerSentEvent.<String>builder()
                            .event(type)
                            .data(payload)
                            .build();
                });
    }

    private String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n");
    }
}
```

---

## 五、会话状态与记忆管理

### 5.1 短期记忆（会话内）

通过 `RedisSaver` 实现跨请求的会话上下文持久化：

```java
@Bean
public RedisSaver redisSaver(RedisConnectionFactory connectionFactory) {
    return RedisSaver.builder()
            .connectionFactory(connectionFactory)
            .keyPrefix("agent:session:")
            .ttl(Duration.ofHours(2))
            .build();
}
```

每次 `agent.call(message, config)` 传入相同 `threadId`，Agent 自动从 Redis 恢复历史消息、工具调用记录与状态，实现多轮连续对话。

### 5.2 长期记忆（跨会话）

在 PostgreSQL 中存储用户偏好与历史查询摘要，通过 `ModelInterceptor` 在每次对话开始时注入：

```java
public class UserPreferenceInterceptor extends ModelInterceptor {

    private final UserPreferenceService preferenceService;

    @Override
    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler handler) {
        String userId = (String) request.getContext().get("userId");
        UserPreference pref = preferenceService.getByUserId(userId);

        if (pref != null) {
            String prefContext = "用户偏好信息：常关注区域=%s，常查指标=%s，上次会话摘要=%s"
                    .formatted(pref.getRegions(), pref.getMetrics(), pref.getLastSummary());
            SystemMessage enhanced = new SystemMessage(
                    request.getSystemMessage().getText() + "\n" + prefContext);
            ModelRequest modified = ModelRequest.builder(request)
                    .systemMessage(enhanced)
                    .build();
            return handler.call(modified);
        }

        return handler.call(request);
    }

    @Override
    public String getName() {
        return "UserPreferenceInterceptor";
    }
}
```

---

## 六、项目工程结构

```
com.alang.langagent
├── LangAgentApplication.java
├── config/
│   ├── AgentConfiguration.java          # ReactAgent Bean 定义
│   ├── PromotionWorkflowConfig.java     # 多Agent DAG工作流
│   ├── McpClientConfig.java             # MCP + Nacos 配置
│   ├── WebMvcConfig.java                # 跨域等 Web 配置
│   └── CorsProperties.java
├── agent/
│   ├── hook/
│   │   ├── MessageTrimmingHook.java     # L1 消息修剪
│   │   └── CustomStopConditionHook.java # 自定义停止条件
│   ├── interceptor/
│   │   ├── GuardrailInterceptor.java    # 输入输出安全护栏
│   │   ├── DataPermissionInterceptor.java # 数据权限注入
│   │   ├── UserPreferenceInterceptor.java # 用户偏好注入
│   │   └── ToolMonitoringInterceptor.java # 工具调用监控/审计
│   └── tool/
│       ├── OmsTools.java                # OMS 库存/订单工具
│       ├── SfaTools.java                # SFA 销量/客户工具
│       └── TpmTools.java                # TPM 促销工具
├── controller/
│   └── AgentController.java             # SSE 流式接口
├── common/
│   ├── exception/
│   │   ├── ErrorCode.java
│   │   └── BizException.java
│   └── response/
│       └── ApiResponse.java
├── advice/
│   ├── GlobalExceptionHandler.java
│   └── GlobalResponseBodyAdvice.java
├── web/
│   ├── RepeatableReadRequestWrapper.java
│   └── RepeatableReadFilter.java
└── service/
    ├── OmsService.java
    ├── SfaService.java
    ├── TpmService.java
    └── UserPreferenceService.java
```

---

## 七、关键技术决策矩阵

| 决策点 | 选项 | 最终选择 | 理由 |
|--------|------|---------|------|
| Agent 框架 | LangChain4j / Spring AI Alibaba / 自研 | **Spring AI Alibaba** | 原生 Spring Boot 集成、Graph 引擎成熟、内置 Hook/Interceptor 体系、企业级 MCP + Nacos 方案 |
| LLM 模型 | GPT-4o / Claude 3.5 / 通义千问 | **通义千问 qwen-max** | 国内合规、DashScope API 低延迟、Spring AI Alibaba 原生适配；可通过 Spring AI 抽象层切换 |
| 会话存储 | 内存 / Redis / MongoDB | **Redis**（`RedisSaver`） | 读写延迟低、支持 TTL 自动过期、Spring AI Alibaba 官方提供 checkpoint 实现 |
| MCP 注册中心 | 无 / Nacos / Consul | **Nacos** | 与 Spring Cloud Alibaba 生态一致、官方 MCP 分布式方案支持 |
| 上下文管理 | 全量保留 / 滑动窗口 / 摘要压缩 | **3 级梯度**（Trim → Summarize → Truncate） | 在 Token 成本与信息保留之间取平衡 |
| 权限模型 | 单层校验 / 多层拦截 | **3 层决策链**（ToolInterceptor → ModelInterceptor → HumanInTheLoop） | 纵深防御，覆盖数据权限、输入安全、高危审批 |
| 前端交互 | 轮询 / WebSocket / SSE | **SSE** | 单向流式推送、HTTP 兼容性好、天然适合 Token 逐字输出 |

---

## 八、实施路线图

### Q2 2026 — 基座搭建

- [ ] 搭建 Spring Boot 3.5 + Spring AI Alibaba 工程骨架
- [ ] 实现单 `ReactAgent` ReAct 闭环，对接 DashScope qwen-max
- [ ] 开发 OMS 库存查询、SFA 销量查询两个核心 `@Tool`
- [ ] 集成 `RedisSaver` 实现多轮对话
- [ ] 实现 L1 消息修剪 + L2 `SummarizationHook`
- [ ] SSE 流式接口上线

### Q3 2026 — 安全与性能

- [ ] 实现 3 层权限拦截体系（DataPermission + Guardrail + HumanInTheLoop）
- [ ] 部署 MCP Server（SFA/OMS/ERP），通过 Nacos 注册发现
- [ ] 开发促销方案生成的多 Agent 并行工作流（`StateGraph`）
- [ ] 工具调用监控与审计日志（`ToolMonitoringInterceptor`）
- [ ] 接入公司统一认证，打通用户身份与数据权限

### Q4 2026 — 多 Agent 演进

- [ ] 扩展 TPM 促销管理全流程工作流（创建→审批→执行→复盘）
- [ ] 引入长期记忆（`UserPreferenceInterceptor`）
- [ ] 对接更多 MCP Server（WMS 仓储、BI 报表）
- [ ] A/B 测试不同 LLM（qwen-max vs qwen-plus）的效果与成本
- [ ] 生产环境压测与调优（参考 Spring AI Alibaba 官方压测数据：2C4G × 2 Pod 可承载约 150 RPS）

---

## 九、风险与应对

| 风险 | 影响 | 应对措施 |
|------|------|---------|
| LLM 幻觉导致错误数据展示 | 业务决策失误 | `GuardrailInterceptor` 后置校验 + 工具返回的数据附带源系统标识 |
| Token 成本超预算 | 运营成本高 | 3 级上下文压缩 + `ModelCallLimitHook` 限制单次最大迭代 + 定期分析 Token 消耗 |
| 工具调用失败（下游系统不可用） | 用户体验差 | `ToolMonitoringInterceptor` 错误重试 + 优雅降级提示 |
| 数据权限绕过 | 数据泄露 | 3 层纵深防御 + 工具层强制注入 WHERE 条件（不依赖 LLM 自觉） |
| 框架版本升级不兼容 | 维护成本 | 锁定 Spring AI Alibaba 大版本、关注 changelog、核心逻辑通过接口隔离 |
