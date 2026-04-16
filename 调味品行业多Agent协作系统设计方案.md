# 调味品行业多 Agent 协作系统设计方案

> 基于 Spring AI Alibaba 框架的多智能体架构设计

---

## 一、设计背景

当单个 Agent 拥有过多工具时，会出现以下问题：

- **工具选择困难**：模型难以做出正确的工具选择决策
- **上下文膨胀**：对话历史增长过大，单一 Agent 难以有效跟踪
- **专业化不足**：无法针对特定领域提供专业服务

Multi-Agent 架构可以将复杂任务拆分，让多个专业化的 Agent 协同工作。

---

## 二、Agent 拆分维度

### 2.1 拆分原则

| 拆分维度 | 说明 | 适用场景 |
|---------|------|---------|
| **业务域** | 按业务系统/数据源拆分 | OMS(订单)、SFA(销售)、TPM(促销)、ERP |
| **能力类型** | 按核心能力拆分 | 查询、分析、报告生成、审批流程 |
| **工具复杂度** | 单个Agent工具数量≤10 | 避免工具选择决策困难 |
| **上下文隔离** | 专业领域知识独立 | 避免单一Prompt过于臃肿 |

### 2.2 Agent 架构图

```
┌─────────────────────────────────────────────────────────────┐
│                    Supervisor Agent (大脑)                   │
│         任务理解、推理、拆分、路由、结果汇总                    │
└─────────────────────┬───────────────────────────────────────┘
                      │
        ┌─────────────┼─────────────┐
        ▼             ▼             ▼
┌───────────┐  ┌───────────┐  ┌───────────┐
│ OMS Agent │  │ SFA Agent │  │ TPM Agent │
│ 订单管理   │   │ 销售自动化 │  │ 促销管理   │
│ 库存查询   │  │ 销量分析   │  │ 活动创建   │
│ 订单状态   │  │ 客户拜访   │  │ 预算管理   │
└───────────┘  └───────────┘  └───────────┘
        │             │             │
        └─────────────┼─────────────┘
                      ▼
              ┌───────────────┐
              │ Utility Agent │
              │ 知识库检索     │
              │ 联网搜索       │
              │ 报告生成       │
              └───────────────┘
```

---

## 三、各 Agent 职责定义

### 3.1 Supervisor Agent (大脑)

**职责：只做推理、思考、任务拆分、路由分发，不执行具体业务**

| 能力 | 说明 |
|-----|------|
| 意图理解 | 分析用户问题的核心诉求 |
| 任务拆解 | 将复杂问题拆解为子任务 |
| 路由决策 | 选择哪个专家Agent处理 |
| 结果汇总 | 整合各Agent输出 |
| 追问澄清 | 信息不足时主动询问 |

### 3.2 专家 Agent 列表

| Agent 名称 | 负责业务域 | 核心工具 | 典型场景 |
|-----------|-----------|---------|---------|
| **OmsAgent** | 订单管理 | queryInventory, queryOrderStatus, queryDelivery | "华东区酱油库存多少？" |
| **SfaAgent** | 销售自动化 | querySales, queryCustomerVisit, queryPerformance | "上季度销量TOP10客户" |
| **TpmAgent** | 促销管理 | queryPromotion, createPromotion, queryBudget | "创建春节促销方案" |
| **UtilityAgent** | 通用工具 | searchKnowledgeBase, webSearch, generateReport | "公司报销制度"、"生成月报" |

---

## 四、目录结构

```
com.alang.langagent
├── config/
│   ├── AgentConfiguration.java          # 单Agent配置（保留）
│   └── MultiAgentConfiguration.java     # 多Agent配置（新增）
├── agent/
│   ├── supervisor/                       # 大脑Agent（新增）
│   │   ├── SupervisorAgentConfig.java
│   │   └── SupervisorPrompt.java
│   ├── expert/                           # 专家Agent（新增）
│   │   ├── OmsAgentConfig.java
│   │   ├── SfaAgentConfig.java
│   │   ├── TpmAgentConfig.java
│   │   └── UtilityAgentConfig.java
│   ├── tool/                             # 业务工具（现有）
│   │   ├── OmsTools.java                 # OMS工具类
│   │   ├── SfaTools.java                 # SFA工具类
│   │   ├── TpmTools.java                 # TPM工具类
│   │   ├── KnowledgeBaseTool.java        # 知识库检索
│   │   └── WebSearchTool.java            # 联网搜索
│   └── interceptor/                      # 拦截器（现有）
```

---

## 五、代码实现方案

### 5.1 专家 Agent 创建

#### OmsAgentConfig.java - 订单管理专家

```java
package com.alang.langagent.agent.expert;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alang.langagent.agent.tool.OmsTools;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class OmsAgentConfig {

    private static final String OMS_AGENT_INSTRUCTION = """
        你是调味品行业的订单管理专家。
        你可以查询和管理以下内容：
        - 库存查询：按区域、产品、仓库维度查询库存
        - 订单状态：查询订单处理进度、物流信息
        - 发货管理：查询发货计划、在途库存
        
        回答原则：
        1. 只处理订单、库存相关的问题
        2. 数据必须通过工具查询，不可编造
        3. 无法处理的问题，明确告知用户原因
        """;

    @Bean
    public ReactAgent omsAgent(
            @Lazy ChatModel chatModel,
            OmsTools omsTools) {
        
        return ReactAgent.builder()
                .name("oms_agent")
                .model(chatModel)
                .instruction(OMS_AGENT_INSTRUCTION)
                .tools(omsTools)
                .outputKey("oms_result")
                .includeContents(false)
                .returnReasoningContents(false)
                .build();
    }
}
```

#### SfaAgentConfig.java - 销售分析专家

```java
package com.alang.langagent.agent.expert;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alang.langagent.agent.tool.SfaTools;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class SfaAgentConfig {

    private static final String SFA_AGENT_INSTRUCTION = """
        你是调味品行业的销售分析专家。
        你可以查询和分析以下内容：
        - 销量数据：按时间、区域、产品、客户维度
        - 客户拜访：拜访记录、拜访计划
        - 业绩分析：销售达成率、增长率
        
        回答原则：
        1. 只处理销售、业绩相关的问题
        2. 数据必须通过工具查询
        3. 涉及趋势分析时，提供数据对比
        """;

    @Bean
    public ReactAgent sfaAgent(
            @Lazy ChatModel chatModel,
            SfaTools sfaTools) {
        
        return ReactAgent.builder()
                .name("sfa_agent")
                .model(chatModel)
                .instruction(SFA_AGENT_INSTRUCTION)
                .tools(sfaTools)
                .outputKey("sfa_result")
                .includeContents(false)
                .returnReasoningContents(false)
                .build();
    }
}
```

#### TpmAgentConfig.java - 促销管理专家

```java
package com.alang.langagent.agent.expert;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alang.langagent.agent.tool.TpmTools;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

@Configuration
public class TpmAgentConfig {

    private static final String TPM_AGENT_INSTRUCTION = """
        你是调味品行业的促销管理专家。
        你可以管理以下内容：
        - 促销活动：创建、查询、修改促销方案
        - 预算管理：查询预算使用情况
        - 费用核销：核销促销费用
        
        回答原则：
        1. 只处理促销、活动相关的问题
        2. 创建/修改操作前需用户确认
        3. 提供数据支持和建议
        """;

    @Bean
    public ReactAgent tpmAgent(
            @Lazy ChatModel chatModel,
            TpmTools tpmTools) {
        
        return ReactAgent.builder()
                .name("tpm_agent")
                .model(chatModel)
                .instruction(TPM_AGENT_INSTRUCTION)
                .tools(tpmTools)
                .outputKey("tpm_result")
                .includeContents(false)
                .returnReasoningContents(false)
                .build();
    }
}
```

#### UtilityAgentConfig.java - 通用工具专家

```java
package com.alang.langagent.agent.expert;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alang.langagent.agent.tool.KnowledgeBaseTool;
import com.alang.langagent.agent.tool.WebSearchTool;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class UtilityAgentConfig {

    private static final String UTILITY_AGENT_INSTRUCTION = """
        你是调味品行业的通用助手。
        你可以提供以下服务：
        - 知识库检索：查询公司制度、流程、产品知识
        - 联网搜索：获取最新新闻、实时数据
        - 报告生成：生成各类分析报告
        
        回答原则：
        1. 优先使用知识库检索内部信息
        2. 实时信息使用联网搜索
        3. 提供准确、完整的信息
        """;

    @Bean
    public ReactAgent utilityAgent(
            @Lazy ChatModel chatModel,
            KnowledgeBaseTool knowledgeBaseTool,
            WebSearchTool webSearchTool) {
        
        return ReactAgent.builder()
                .name("utility_agent")
                .model(chatModel)
                .instruction(UTILITY_AGENT_INSTRUCTION)
                .tools(mergeTools(knowledgeBaseTool, webSearchTool))
                .outputKey("utility_result")
                .includeContents(false)
                .returnReasoningContents(false)
                .build();
    }

    private ToolCallback[] mergeTools(Object... toolObjects) {
        List<ToolCallback> callbacks = new ArrayList<>();
        for (Object tool : toolObjects) {
            ToolCallback[] from = ToolCallbacks.from(tool);
            callbacks.addAll(java.util.Arrays.asList(from));
        }
        return callbacks.toArray(new ToolCallback[0]);
    }
}
```

### 5.2 Supervisor Agent (大脑) 创建

#### SupervisorAgentConfig.java

```java
package com.alang.langagent.agent.supervisor;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.supervisor.SupervisorAgent;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import java.util.List;

@Configuration
public class SupervisorAgentConfig {

    /**
     * Supervisor 系统提示词：定义路由规则和决策逻辑
     */
    private static final String SUPERVISOR_SYSTEM_PROMPT = """
        你是调味品行业AI智能助手的核心大脑。
        你的职责是理解用户意图，将任务分派给合适的专业Agent。
        
        ## 可调用的专业Agent：
        
        1. oms_agent - 订单管理专家
           - 适用：库存查询、订单状态、发货管理
           - 关键词：库存、订单、发货、在途、仓库
        
        2. sfa_agent - 销售分析专家
           - 适用：销量查询、业绩分析、客户拜访
           - 关键词：销量、业绩、客户、拜访、增长率
        
        3. tpm_agent - 促销管理专家
           - 适用：促销活动、预算管理、费用核销
           - 关键词：促销、活动、预算、费用、核销
        
        4. utility_agent - 通用工具专家
           - 适用：知识库检索、联网搜索、报告生成
           - 关键词：制度、流程、最新新闻、生成报告
        
        ## 决策规则：
        
        1. 先分析用户问题的核心诉求
        2. 根据关键词匹配对应的专业Agent
        3. 如果涉及多个领域，可以并行调用多个Agent
        4. 如果无法确定，优先调用utility_agent检索知识库
        5. 如果信息不足，主动追问用户澄清
        
        ## 输出格式：
        
        你需要返回JSON格式的路由决策：
        {
          "reasoning": "分析过程",
          "selected_agents": ["oms_agent", "sfa_agent"],
          "parallel": true,
          "clarification_needed": false
        }
        """;

    /**
     * Supervisor Agent：负责路由决策和结果汇总
     */
    @Bean
    public SupervisorAgent supervisorAgent(
            @Lazy ChatModel chatModel,
            ReactAgent omsAgent,
            ReactAgent sfaAgent,
            ReactAgent tpmAgent,
            ReactAgent utilityAgent,
            MemorySaver memorySaver) {
        
        return SupervisorAgent.builder()
                .name("supervisor_agent")
                .model(chatModel)
                .systemPrompt(SUPERVISOR_SYSTEM_PROMPT)
                .subAgents(List.of(omsAgent, sfaAgent, tpmAgent, utilityAgent))
                .saver(memorySaver)
                .maxIterations(5)
                .build();
    }
}
```

### 5.3 使用 StateGraph 编排多 Agent (可选方案)

```java
package com.alang.langagent.config;

import com.alibaba.cloud.ai.graph.StateGraph;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MultiAgentConfiguration {

    /**
     * 方案二：使用 StateGraph 手动编排（更灵活）
     * 适用于固定流程的复杂工作流
     */
    // @Bean
    // public StateGraph condimentWorkflow(
    //         ReactAgent omsAgent,
    //         ReactAgent sfaAgent,
    //         ReactAgent tpmAgent,
    //         ReactAgent utilityAgent,
    //         ReactAgent reportAgent) {
    //     
    //     StateGraph graph = new StateGraph("condiment_workflow")
    //             // 添加节点
    //             .addNode("input_parser", parseInputNode())
    //             .addNode("oms", omsAgent.asNode(false, false))
    //             .addNode("sfa", sfaAgent.asNode(false, false))
    //             .addNode("tpm", tpmAgent.asNode(false, false))
    //             .addNode("utility", utilityAgent.asNode(false, false))
    //             .addNode("report", reportAgent.asNode(true, true))
    //             .addNode("output", outputNode())
    //             
    //             // 定义边（执行顺序）
    //             .addEdge("input_parser", "oms")
    //             .addEdge("input_parser", "sfa")  // 并行执行
    //             .addEdge("oms", "report")
    //             .addEdge("sfa", "report")
    //             .addEdge("report", "output");
    //     
    //     return graph;
    // }
}
```

---

## 六、四种协作模式对比

| 模式 | 适用场景 | 控制流 | 实现方式 |
|-----|---------|-------|---------|
| **SequentialAgent** | 有明确顺序的工作流 | 串行 | 写作→审核→翻译 |
| **ParallelAgent** | 独立任务并行执行 | 并行 | 同时查OMS+SFA |
| **LlmRoutingAgent** | 单次路由，无状态 | 路由决策 | 问题分类后分发 |
| **SupervisorAgent** | 多步循环路由 | 集中控制 | **大脑Agent推荐** |

### 选择建议

| 问题 | SequentialAgent | ParallelAgent | LlmRoutingAgent | SupervisorAgent |
|-----|----------------|---------------|-----------------|-----------------|
| 需要集中控制工作流程？ | ❌ | ❌ | ❌ | ✅ |
| 支持多轮对话？ | ✅ | ❌ | ❌ | ✅ |
| 支持并行执行？ | ❌ | ✅ | ✅ | ✅ |
| 支持追问澄清？ | ❌ | ❌ | ❌ | ✅ |

---

## 七、关键配置参数说明

| 参数 | 作用 | 推荐值 |
|-----|------|-------|
| `includeContents` | 是否继承父流程上下文 | 专家Agent设 `false` |
| `returnReasoningContents` | 是否返回推理过程 | 专家Agent设 `false` |
| `outputKey` | 输出结果的键名 | 便于后续引用如 `{oms_result}` |
| `maxIterations` | 最大迭代次数 | 3-5次，避免无限循环 |

### 参数详解

**includeContents**
- `true`: 子 Agent 可以看到父流程中所有 Agent 的推理过程和输出
- `false`: 子 Agent 只看到自己的 instruction，专注自己的任务

**returnReasoningContents**
- `true`: 将子 Agent 的推理过程返回给父流程
- `false`: 只返回最终结果，减少上下文大小

**outputKey**
- 定义输出结果的键名
- 后续 Agent 可通过 `{outputKey}` 占位符引用

---

## 八、Instruction 占位符用法

### 支持的占位符

| 占位符 | 说明 | 使用场景 |
|-------|------|---------|
| `{input}` | 用户输入的原始内容 | 第一个Agent或需要用户输入的 Agent |
| `{outputKey}` | 引用其他Agent通过 outputKey 存储的输出 | 顺序执行中，后续Agent引用前面Agent的输出 |
| `{stateKey}` | 引用状态中的任意键值 | 访问状态中的任何数据 |

### 使用示例

```java
// 第一个Agent：使用 {input} 获取用户输入
ReactAgent writerAgent = ReactAgent.builder()
    .name("writer_agent")
    .instruction("请根据用户的提问进行回答：{input}。")
    .outputKey("article")
    .build();

// 第二个Agent：使用 {article} 引用第一个Agent的输出
ReactAgent reviewerAgent = ReactAgent.builder()
    .name("reviewer_agent")
    .instruction("请对文章进行评审修正：\n{article}")
    .outputKey("reviewed_article")
    .build();
```

---

## 九、调用示例

### Controller 层

```java
package com.alang.langagent.controller;

import com.alibaba.cloud.ai.graph.OverAllState;
import com.alibaba.cloud.ai.graph.agent.supervisor.SupervisorAgent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.Optional;

@RestController
@RequestMapping("/api/agent")
public class MultiAgentController {

    private final SupervisorAgent supervisorAgent;

    public MultiAgentController(SupervisorAgent supervisorAgent) {
        this.supervisorAgent = supervisorAgent;
    }

    @PostMapping("/chat")
    public String chat(@RequestBody ChatRequest request) {
        // Supervisor Agent 自动路由到合适的专家Agent
        Optional<OverAllState> result = supervisorAgent.invoke(request.getMessage());
        
        if (result.isPresent()) {
            OverAllState state = result.get();
            return state.value("output")
                    .map(Object::toString)
                    .orElse("抱歉，无法处理您的问题");
        }
        return "处理失败";
    }

    @PostMapping("/chat/stream")
    public Flux<String> chatStream(@RequestBody ChatRequest request) {
        // 流式响应
        return supervisorAgent.stream(request.getMessage())
                .map(output -> {
                    if (output instanceof StreamingOutput streamingOutput) {
                        return streamingOutput.getContent();
                    }
                    return "";
                });
    }
}
```

---

## 十、业务工具类示例

### OmsTools.java - 订单管理工具

```java
package com.alang.langagent.agent.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class OmsTools {

    @Tool(description = "查询库存：按区域、产品或仓库维度查询库存数量")
    public String queryInventory(
            @ToolParam(description = "区域名称，如：华东、华北") String region,
            @ToolParam(description = "产品名称或编码") String product,
            @ToolParam(description = "仓库名称") String warehouse) {
        // 实际调用 OMS 服务查询库存
        return String.format("查询结果：区域=%s, 产品=%s, 仓库=%s, 库存=1000件", 
                region, product, warehouse);
    }

    @Tool(description = "查询订单状态：查询订单的处理进度和物流信息")
    public String queryOrderStatus(
            @ToolParam(description = "订单编号") String orderNo) {
        // 实际调用 OMS 服务查询订单
        return String.format("订单 %s 状态：已发货，预计3天内到达", orderNo);
    }
}
```

---

## 十一、实施路线图

### 第一阶段：基础设施搭建

- [ ] 创建 `agent/supervisor/` 目录结构
- [ ] 创建 `agent/expert/` 目录结构
- [ ] 实现 SupervisorAgentConfig
- [ ] 实现 OmsAgentConfig（含 OmsTools）

### 第二阶段：专家 Agent 扩展

- [ ] 实现 SfaAgentConfig（含 SfaTools）
- [ ] 实现 TpmAgentConfig（含 TpmTools）
- [ ] 实现 UtilityAgentConfig

### 第三阶段：集成测试

- [ ] 单 Agent 功能测试
- [ ] 多 Agent 路由测试
- [ ] 并行调用测试
- [ ] 多轮对话测试

### 第四阶段：生产部署

- [ ] 配置 RedisSaver（会话持久化）
- [ ] 接入 Nacos MCP（工具注册发现）
- [ ] 性能压测与调优

---

## 十二、参考资料

- [Spring AI Alibaba 多智能体文档](https://java2ai.com/docs/frameworks/agent-framework/advanced/multi-agent)
- [LangChain Multi-Agent Architecture](https://blog.langchain.com/choosing-the-right-multi-agent-architecture/)
- [Azure AI Agent Orchestration Patterns](https://learn.microsoft.com/en-us/azure/architecture/ai-ml/guide/ai-agent-design-patterns)
