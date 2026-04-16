# LangAgent 架构分析与优化建议

> 生成日期：2026-04-13  
> 对话主题：ReactAgent 架构分析、Harness Engineering 实践、Agent 稳定性与准确度优化

---

## 一、ReactAgent 是否实现了思考-行动-观察循环？

### 结论

**是的，已完整实现 ReAct（Thought-Action-Observation）循环模式。**

### 架构分析

通过分析 [ReactAgent](file:///F:/software/workspace-idea/lang_agent/target/sources/com/alibaba/cloud/ai/graph/agent/ReactAgent.class) 的源码，确认其内部通过 `StateGraph` 构建了两个核心节点：

| 节点名 | 对应阶段 | 职责 |
|--------|---------|------|
| `_AGENT_MODEL_` | **思考 (Thought)** | LLM 接收消息历史，推理并决定是否需要调用工具 |
| `_AGENT_TOOL_` | **行动 (Action)** | 执行 LLM 决策的工具调用，产生 Observation |

### 循环路由逻辑

```
_AGENT_MODEL_ ──→ 模型返回包含 ToolCall？──→ 是 ──→ _AGENT_TOOL_ ──→ 回到 _AGENT_MODEL_（观察结果，再次思考）
                              │
                              └──→ 否 ──→ __END__（输出最终答案）
```

### 循环终止条件

通过 `ModelCallLimitHook` 限制模型调用次数上限为 **7 次**（[AgentConfiguration.java#L64](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/config/AgentConfiguration.java#L64)），防止无限循环。

### 完整流程示例

```
用户提问 "公司有哪些促销政策？"
  │
  ▼
[思考] _AGENT_MODEL_ (qwen-plus 推理)
  │ → Hook: MessageTrimmingHook → SummarizationHook → ModelCallLimitHook(上限7次)
  │ → Interceptor: GuardrailModelInterceptor → ModelLoggingInterceptor
  │ → ChatModel.call()
  │ → LLM 决定：需要调用 searchKnowledgeBase 工具
  │
  ▼
[行动] _AGENT_TOOL_ (执行 searchKnowledgeBase)
  │ → Interceptor: DataPermissionToolInterceptor (权限校验)
  │ → 执行向量检索，返回文档片段
  │
  ▼
[观察] 工具结果作为 ToolResponseMessage 追加到消息历史
  │
  ▼
[思考] _AGENT_MODEL_ (再次推理)
  │ → LLM 观察到知识库检索结果，决定是否还需要更多信息
  │ → 若不需要 → 无 ToolCall → 输出最终答案 → __END__
  │ → 若需要 → 再次调用工具 → 循环继续
```

---

## 二、Harness Engineering 设计在项目中是如何体现的？

### 什么是 Harness Engineering？

**核心理念**：LLM 本身只是引擎，真正决定效果的是围绕它构建的上下文管道（harness）——即系统性地控制"模型能看到什么、在什么时候看到、以什么格式看到"。

### 项目中的五层体现

#### 第一层：指令工程（Instruction Engineering）

**对应组件**：[CONDIMENT_ASSISTANT_INSTRUCTION](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/config/AgentConfiguration.java#L34-L55)

| 维度 | 体现 |
|------|------|
| **角色定义** | "你是调味品行业的 AI 智能助手，服务于公司的销售管理团队" |
| **能力边界声明** | 明确告知 Agent 可用的 3 个工具及其适用场景 |
| **行为约束** | 6 条原则：数据驱动、知识优先、权限感知、结构化输出、主动确认、分段清晰 |
| **输出格式规范** | 详细规定 Markdown 格式要求（列表、表格、标题、加粗等） |

#### 第二层：上下文窗口管理（Context Window Management）

**3 个 Hook，在 BEFORE_MODEL 阶段逐级收缩上下文**：

| Hook | 文件 | 上下文工程作用 |
|------|------|--------------|
| **MessageTrimmingHook** | [MessageTrimmingHook.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/hook/MessageTrimmingHook.java) | **L1 硬裁剪**：消息数 > 20 条时，保留 SystemMessage + 最近 20 条 |
| **SummarizationHook** | [AgentConfiguration.java#L68-L74](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/config/AgentConfiguration.java#L68) | **L2 智能压缩**：Token > 4000 时用 LLM 将旧消息摘要化，保留最近 10 条 |
| **ModelCallLimitHook** | [AgentConfiguration.java#L63-L65](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/config/AgentConfiguration.java#L63) | **循环熔断**：模型调用 ≥ 7 次时强制终止 ReAct 循环 |

#### 第三层：安全上下文控制（Safety Context Control）

**2 个 Interceptor，在关键管道节点设置检查点**：

| Interceptor | 文件 | 上下文工程作用 |
|-------------|------|--------------|
| **GuardrailModelInterceptor** | [GuardrailModelInterceptor.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/interceptor/GuardrailModelInterceptor.java) | **输入护栏**：扫描 URL，验证格式合法性，无效 URL 直接拒绝 |
| **DataPermissionToolInterceptor** | [DataPermissionToolInterceptor.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/interceptor/DataPermissionToolInterceptor.java) | **工具权限**：预留数据权限注入点 |

#### 第四层：工具上下文注入（Tool Context Injection）

**3 个 Tool，为模型注入外部世界的信息**：

| Tool | 文件 | 上下文工程作用 |
|------|------|--------------|
| **KnowledgeBaseTool** | [KnowledgeBaseTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/KnowledgeBaseTool.java) | **私有知识注入**：从向量库检索企业知识，返回带来源标注的文档片段 |
| **WebSearchTool** | [WebSearchTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/WebSearchTool.java) | **实时信息注入**：通过 DashScope 联网搜索获取最新信息 |
| **PDFGenerationTool** | [PDFGenerationTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/PDFGenerationTool.java) | **输出格式扩展**：将模型文本输出转化为 PDF 文件 |

**关键设计细节**：

- 每个 `@Tool(description=...)` 的描述本身就是上下文工程的一部分，告诉模型何时该调用、如何调用
- KnowledgeBaseTool 返回结果带 `【来源: xxx】` 标注，为模型提供溯源上下文
- WebSearchTool 返回带 `【引用来源】` 的搜索结果，同样提供溯源上下文

#### 第五层：记忆持久化（Memory Persistence）

**对应组件**：`MemorySaver` + `threadId`

| 维度 | 体现 |
|------|------|
| **短期记忆** | MemorySaver 基于 threadId 保存对话状态 |
| **ReAct 循环内记忆** | 工具调用的 ToolResponseMessage 自动追加到消息历史 |

---

## 三、尚未实现但已验证有效的优化思路

### P0 优先级（极低/低成本，高收益）

#### 1. Few-Shot 示例注入

**问题**：Instruction 全是规则描述（6 条原则），**没有一个示例**。

**已验证效果**：Anthropic 明确指出"示例比规则更有效"。LLM 是模式匹配器，示例直接提供行为模式。

**实现方式**：

在 Instruction 中追加 2-3 个典型场景示例：

```
用户: 上个月华东区酱油销量如何？
思考: 这需要查SFA销量数据，调用querySales工具。
行动: 调用 querySales(region="华东", category="酱油")
观察: 华东区酱油上月销量12,580箱，同比增长8.3%
回答: 上月华东区酱油销量为 **12,580 箱**，同比增长 **8.3%**。
```

**代码修改量**：约 10 行（只改 Instruction 文本）

#### 2. 工具描述精准化

**问题**：工具描述有歧义。例如 `searchKnowledgeBase` 说"知识性问题"，但行业新闻算不算？

**已验证效果**：Anthropic 指出"如果人类工程师都无法确定该用哪个工具，AI 也不可能做得更好"。

**实现方式**：

给每个 `@Tool(description=...)` 增加边界说明：

```java
@Tool(description = "从企业知识库检索文档片段。"
    + "适用：公司制度、产品知识、销售策略等内部信息。"
    + "不适用：最新新闻、实时数据（请用 webSearch）。"
    + "优先级：当问题可能同时涉及内部知识和外部信息时，先调用本工具。")
public String searchKnowledgeBase(...) { }
```

**代码修改量**：约 6 行（改 3 个注解）

#### 3. 工具调用错误反馈优化

**问题**：工具失败时返回简单错误字符串，模型无法自主纠错重试。

**实现方式**：

让错误信息具有指导性，帮助模型自主决策下一步：

```java
// 当前
return "搜索请求失败，HTTP 状态码: 503";

// 优化后
return "联网搜索暂时不可用（HTTP 503）。建议：1) 稍后重试；"
     + "2) 改用 searchKnowledgeBase 查询知识库；"
     + "3) 基于已有知识回答并标注'非实时信息'。";
```

**代码修改量**：约 8 行

---

### P1 优先级（中低成本，高收益）

#### 4. 输出护栏（Output Guardrails）

**问题**：只有输入护栏（URL 校验），**没有输出护栏**。

- 模型可能输出敏感信息（PII、内部价格数据）
- 模型可能产生幻觉后以高度自信的语气输出
- 无合规性校验

**实现方式**：

新增 `OutputGuardrailInterceptor`，在模型返回后校验输出：

```java
@Component
public class OutputGuardrailInterceptor extends ModelInterceptor {
    @Override
    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler handler) {
        ModelResponse response = handler.call(request);
        // 1. 幻觉检测：检查回答是否与检索到的上下文一致
        // 2. PII 过滤：扫描输出中的身份证号、手机号等
        // 3. 合规标记：对不合规输出添加警告或重试
        return response;
    }
}
```

**代码修改量**：约 20 行（新建类 + 注册到 Agent）

#### 5. Human-in-the-Loop（人工审批）

**现状**：设计方案 V3.0 中已规划，代码未实现。

**重要性**：高危操作（修改促销预算、取消订单）无人工确认可能造成业务损失。

**实现方式**：

```java
@Bean
public HumanInTheLoopHook humanInTheLoopHook() {
    return HumanInTheLoopHook.builder()
            .toolNames("updatePromotionBudget", "cancelOrder", "adjustPrice")
            .build();
}
```

**代码修改量**：约 6 行

#### 6. 自我反思与纠错（Self-Reflection）

**现状**：ReAct 循环是"思考→行动→观察"，**缺少反思环节**。

**已验证效果**：Reflexion 等论文证实，自我审查可提升准确率 15-25%。

**实现方式**：

通过 `AFTER_MODEL` Hook，在模型产生纯文本回复时注入反思提示：

```java
@Component
@HookPositions({HookPosition.AFTER_MODEL})
public class SelfReflectionHook extends MessagesModelHook {
    
    @Override
    public AgentCommand afterModel(List<Message> previousMessages, RunnableConfig config) {
        // 当模型产生纯文本回复（非工具调用）时，注入反思提示
        // "请审视你的回答：是否有未基于工具结果或知识库的断言？"
        // 模型可以选择修正或确认
        return new AgentCommand(previousMessages);
    }
}
```

**代码修改量**：约 30 行（新建 Hook + 注册）

---

### P2 优先级（中成本，中收益）

#### 7. 缓存机制

**作用**：减少重复推理开销。用户重复提问时直接返回缓存结果。

**实现位置**：ToolInterceptor 或 ModelInterceptor 层。

- **语义缓存**：对用户输入做 embedding，与历史 query 做相似度匹配
- **工具结果缓存**：对工具调用结果做短期缓存（如知识库检索结果 5 分钟内有效）

**代码修改量**：约 40 行

#### 8. 可观测性与评估体系

**现状**：只有日志记录，缺少结构化指标。

**需要指标**：

| 指标类别 | 具体指标 | 作用 |
|---------|---------|------|
| **轨迹指标** | 工具调用成功率、平均 ReAct 循环次数、工具选择准确率 | 诊断 Agent 决策质量 |
| **结果指标** | 任务完成率、用户满意度、幻觉率 | 衡量最终效果 |
| **效率指标** | 端到端延迟、Token 消耗、缓存命中率 | 优化成本 |

**实现方式**：扩展现有 `ModelLoggingInterceptor`，增加结构化指标采集。

**代码修改量**：约 50 行

---

## 四、优先级排序总结

| 优先级 | 优化方向 | 成本 | 收益 | 是否需要新文件 |
|-------|---------|-----|-----|---------------|
| **P0** | Few-Shot 示例注入 | 极低（改文本） | 高 | 否 |
| **P0** | 工具描述精准化 | 极低（改注解） | 高 | 否 |
| **P0** | 错误反馈优化 | 低（改返回值） | 中高 | 否 |
| **P1** | 输出护栏 | 低（新增 Interceptor） | 高 | 是 |
| **P1** | Human-in-the-Loop | 极低（1 个 Bean） | 高 | 否 |
| **P1** | 自我反思与纠错 | 中（新增 Hook） | 高 | 是 |
| **P2** | 缓存机制 | 中 | 中 | 是 |
| **P2** | 评估体系 | 中 | 中 | 是 |

### 核心建议

**先做 P0 的三项**（只需改文本和注解，不写新代码），效果立竿见影。

---

## 五、Harness Engineering 全景图

```
┌─────────────────────────────────────────────────────────────┐
│                    Harness Engineering 全景                  │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  ┌──────────────┐  指令层：锚定角色、能力、行为规范           │
│  │  Instruction  │  "你是调味品行业AI助手..."                 │
│  └──────┬───────┘                                           │
│         ▼                                                   │
│  ┌──────────────┐  窗口层：控制模型能看到多少历史              │
│  │  3 Hooks      │  修剪 → 压缩 → 熔断                      │
│  └──────┬───────┘                                           │
│         ▼                                                   │
│  ┌──────────────┐  安全层：控制模型不该看到/做什么             │
│  │  2 Interceptors│  护栏(输入) + 权限(工具)                  │
│  └──────┬───────┘                                           │
│         ▼                                                   │
│  ┌──────────────┐  工具层：注入外部世界信息                    │
│  │  3 Tools      │  知识库(私有) + 搜索(实时) + PDF(输出)     │
│  └──────┬───────┘                                           │
│         ▼                                                   │
│  ┌──────────────┐  记忆层：跨轮次保持上下文                    │
│  │  MemorySaver  │  threadId → 对话状态持久化                 │
│  └──────────────┘                                           │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

**核心思想**：不是简单地调用 LLM，而是系统性地工程化 LLM 的上下文管道。每一层都有明确的职责边界，且通过 Spring AI Alibaba 的 Hooks/Interceptors 机制实现了关注点分离。

---

## 附录：相关文件清单

| 文件 | 作用 |
|------|------|
| [AgentConfiguration.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/config/AgentConfiguration.java) | 主 Agent 配置：Instruction、Hooks、Interceptors、Tools |
| [MessageTrimmingHook.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/hook/MessageTrimmingHook.java) | L1 消息修剪 |
| [GuardrailModelInterceptor.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/interceptor/GuardrailModelInterceptor.java) | 输入护栏（URL 校验） |
| [ModelLoggingInterceptor.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/interceptor/ModelLoggingInterceptor.java) | 模型调用日志记录 |
| [DataPermissionToolInterceptor.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/interceptor/DataPermissionToolInterceptor.java) | 工具层数据权限拦截 |
| [KnowledgeBaseTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/KnowledgeBaseTool.java) | 知识库检索工具 |
| [WebSearchTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/WebSearchTool.java) | 联网搜索工具（DashScope） |
| [PDFGenerationTool.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/agent/tool/PDFGenerationTool.java) | PDF 生成工具 |
| [RagDocumentReader.java](file:///F:/software/workspace-idea/lang_agent/src/main/java/com/alang/langagent/rag/RagDocumentReader.java) | RAG 文档读取与向量库管理 |

---

*本文档基于对 Spring AI Alibaba ReactAgent 源码分析、Anthropic 上下文工程指南、行业最佳实践及项目代码审查生成。*
