# Spring AI Agent Utils 工具库分析

> Spring AI 社区提供的 Agent 工具库，重新实现 Claude Code 核心能力

---

## 一、概述

**Spring AI Agent Utils** 是 Spring AI 社区提供的工具库，将 Claude Code 的核心能力重新实现为 Spring AI 工具，支持构建复杂的 Agent 应用。

### 项目地址

- GitHub: https://github.com/spring-ai-community/spring-ai-agent-utils
- 文档: https://spring-ai-community.github.io/spring-ai-agent-utils/

### 核心能力

- 文件操作
- Shell 执行
- 网络访问
- 任务管理
- 可扩展 Agent 技能

---

## 二、Maven 依赖配置

### 使用 BOM 管理版本

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springaicommunity</groupId>
            <artifactId>spring-ai-agent-utils-bom</artifactId>
            <version>0.7.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.springaicommunity</groupId>
        <artifactId>spring-ai-agent-utils</artifactId>
    </dependency>
</dependencies>
```

### 直接引入核心库

```xml
<dependency>
    <groupId>org.springaicommunity</groupId>
    <artifactId>spring-ai-agent-utils</artifactId>
    <version>0.7.0</version>
</dependency>
```

### 环境要求

- Java 17+
- Spring Boot 3.x / 4.x
- Spring AI 2.0.0-M4 或更高版本

---

## 三、核心工具列表

### 3.1 完全免费的本地工具

这些工具仅在 JVM 进程内执行，不涉及外部 API 调用：

| 工具类 | 功能 | 典型使用场景 |
|-------|------|-------------|
| **FileSystemTools** | 文件读写编辑 | 文档处理、代码生成、配置修改 |
| **ShellTools** | 执行 Shell 命令 | 运行脚本、系统命令、构建操作 |
| **GrepTool** | 代码搜索（纯 Java 实现） | 正则搜索文件内容、代码分析 |
| **GlobTool** | 文件模式匹配 | 按名称查找文件、目录遍历 |
| **TodoWriteTool** | 任务管理 | 结构化任务跟踪、进度管理 |
| **AgentEnvironment** | 运行时环境信息 | 获取环境变量、Git 状态 |

### 3.2 需要外部 API 的工具

这些工具需要调用第三方服务，可能产生费用：

| 工具类 | 依赖服务 | 收费模式 |
|-------|---------|---------|
| **BraveWebSearchTool** | Brave Search API | 按调用次数收费（免费版 2000次/月） |
| **SmartWebFetchTool** | 传入的 ChatModel | 消耗 Token（AI 摘要） |

### 3.3 其他能力工具

| 工具类 | 功能 | 说明 |
|-------|------|------|
| **AskUserQuestionTool** | 用户交互问答 | 多选项澄清问题 |
| **SkillsTool** | 可组合技能模块 | Markdown 定义的可复用技能 |
| **AutoMemoryTools** | 长期记忆 | 跨对话持久化记忆 |
| **TaskTool** | 多 Agent 编排 | 委托子 Agent 执行复杂任务 |

---

## 四、收费机制详解

### 4.1 费用分析总览

| 阶段 | 是否收费 | 说明 |
|-----|---------|------|
| 工具类代码执行 | ❌ 免费 | 本地 JVM 运行 |
| 工具调用决策 | ✅ 消耗 Token | 工具定义作为 System Prompt 的一部分 |
| 工具执行（本地） | ❌ 免费 | 如 FileSystemTools |
| 工具执行（外部 API） | ⚠️ 可能收费 | 如 BraveWebSearchTool |
| 工具结果返回模型 | ✅ 消耗 Token | 工具结果作为上下文 |
| 模型生成回答 | ✅ 消耗 Token | 最终响应生成 |

### 4.2 各工具收费详情

#### FileSystemTools / ShellTools / GrepTool / GlobTool

```
费用: 完全免费
Token消耗: 仅工具定义部分（约 100-200 tokens）
外部依赖: 无
```

#### BraveWebSearchTool

```
费用: 按 API 调用次数收费
  - 免费版: 2000 次/月
  - 付费版: $3/月起
Token消耗: 工具定义 + 搜索结果（约 500 tokens）
外部依赖: Brave API Key
```

#### SmartWebFetchTool

```
费用: 按使用的 ChatModel 计费
Token消耗: 
  - 输入: 网页内容（可能 2000-5000 tokens）
  - 输出: 摘要内容（约 500 tokens）
外部依赖: ChatModel 实例
```

### 4.3 Token 消耗完整链路

```
用户提问 → 模型决定是否调用工具 → 工具执行 → 模型生成最终回答
   ↑              ↑                    ↑              ↑
 免费         消耗 Token           可能收费        消耗 Token
```

**示例：抓取网页并摘要**

```
1. 模型决策调用 SmartWebFetchTool
   - 消耗: Input Token (~100 tokens，包含工具定义)

2. SmartWebFetchTool 执行抓取
   - 消耗: 输入 Token (~2500 tokens，网页内容)
   - 消耗: 输出 Token (~500 tokens，摘要)

3. 模型基于摘要生成回答
   - 消耗: Input Token (~500 tokens)
   - 消耗: Output Token (~300 tokens)

总消耗: ~3900 tokens
假设 qwen-plus: ¥0.008/千 tokens
单次费用: 3900 × 0.008 ÷ 1000 = ¥0.031
```

---

## 五、使用示例

### 5.1 基础配置

```java
@SpringBootApplication
public class Application {

    @Bean
    CommandLineRunner demo(
            ChatClient.Builder chatClientBuilder,
            @Value("${BRAVE_API_KEY:}") String braveApiKey) {

        return args -> {
            ChatClient chatClient = chatClientBuilder
                // 核心工具
                .defaultTools(
                    ShellTools.builder().build(),
                    FileSystemTools.builder().build(),
                    GrepTool.builder().build(),
                    GlobTool.builder().build(),
                    SmartWebFetchTool.builder(chatClientBuilder.clone().build()).build(),
                    BraveWebSearchTool.builder(braveApiKey).build()
                )
                // 任务管理
                .defaultTools(TodoWriteTool.builder().build())
                // 用户交互
                .defaultTools(AskUserQuestionTool.builder()
                    .questionHandler(new CommandLineQuestionHandler())
                    .build())
                .build();

            String response = chatClient
                .prompt("Search for Spring AI documentation and summarize it")
                .call()
                .content();
        };
    }
}
```

### 5.2 在 ReactAgent 中使用

```java
ReactAgent agent = ReactAgent.builder()
    .name("coding_assistant")
    .model(chatModel)
    .instruction("你是一个 AI 编程助手...")
    .tools(
        ShellTools.builder().build(),
        FileSystemTools.builder().build(),
        GrepTool.builder().build(),
        GlobTool.builder().build(),
        TodoWriteTool.builder().build()
    )
    .build();
```

---

## 六、与 Spring AI Alibaba 集成

### 6.1 兼容性说明

Spring AI Agent Utils 基于 Spring AI API 构建，与 Spring AI Alibaba 兼容：

| 组件 | 兼容性 | 说明 |
|-----|-------|------|
| ChatModel | ✅ 兼容 | 使用 Spring AI 标准接口 |
| ToolCallback | ✅ 兼容 | 使用 Spring AI 标准接口 |
| ReactAgent | ⚠️ 需适配 | Spring AI Alibaba 有自己的 ReactAgent |

### 6.2 在调味品项目中的建议

**推荐使用的工具：**

| 工具 | 推荐度 | 理由 |
|-----|-------|------|
| FileSystemTools | ⭐⭐⭐⭐⭐ | 免费实用，可用于报告生成 |
| ShellTools | ⭐⭐⭐⭐ | 免费实用，可执行系统命令 |
| GrepTool | ⭐⭐⭐⭐ | 免费实用，代码搜索 |
| GlobTool | ⭐⭐⭐⭐ | 免费实用，文件查找 |
| TodoWriteTool | ⭐⭐⭐ | 任务管理，复杂流程可用 |
| BraveWebSearchTool | ⭐⭐ | 已有 WebSearchTool（百炼联网搜索） |
| SmartWebFetchTool | ⭐⭐ | 消耗额外 Token |

**不推荐使用的工具：**

| 工具 | 原因 |
|-----|------|
| TaskTool | Spring AI Alibaba 有自己的 SupervisorAgent |
| AutoMemoryTools | Spring AI Alibaba 有自己的长期记忆机制 |

---

## 七、费用优化建议

### 7.1 优先使用免费工具

```java
.tools(
    FileSystemTools.builder().build(),  // 免费
    ShellTools.builder().build(),       // 免费
    GrepTool.builder().build(),         // 免费
    GlobTool.builder().build(),         // 免费
    TodoWriteTool.builder().build()     // 免费
)
```

### 7.2 控制 SmartWebFetchTool 使用频率

在 System Prompt 中限制使用条件：

```
仅当网页内容超过 3000 字且用户需要摘要时，才使用 SmartWebFetchTool。
简单网页直接使用搜索结果即可。
```

### 7.3 监控 Token 消耗

```java
// 在拦截器中记录工具调用前后的 Token 变化
@Override
public ModelCallResponse interceptModelCall(ModelCallRequest request, ModelCallHandler handler) {
    // 调用前
    log.info("工具调用前准备...");
    
    ModelCallResponse response = handler.call(request);
    
    // 调用后
    Usage usage = response.getResponse().getMetadata().getUsage();
    log.info("工具调用消耗 - 输入Token: {}, 输出Token: {}", 
        usage.getPromptTokens(), usage.getGenerationTokens());
    
    return response;
}
```

---

## 八、工具详细说明

### 8.1 FileSystemTools

文件操作工具，支持：
- 读取文件内容
- 写入文件
- 编辑文件（精确替换）
- 创建目录
- 删除文件

```java
FileSystemTools tools = FileSystemTools.builder()
    .baseDirectory("/path/to/workspace")  // 限制工作目录
    .build();
```

### 8.2 ShellTools

Shell 命令执行工具，支持：
- 执行命令
- 超时控制
- 后台进程管理
- 输出过滤

```java
ShellTools tools = ShellTools.builder()
    .timeout(Duration.ofSeconds(30))  // 超时设置
    .build();
```

### 8.3 GrepTool

代码搜索工具（纯 Java 实现的 grep），支持：
- 正则表达式搜索
- Glob 文件过滤
- 多种输出模式

```java
GrepTool tool = GrepTool.builder()
    .ignoreCase(true)  // 忽略大小写
    .build();
```

### 8.4 GlobTool

文件模式匹配工具，支持：
- Glob 语法
- 递归搜索
- 排除模式

```java
GlobTool tool = GlobTool.builder().build();
```

### 8.5 TodoWriteTool

任务管理工具，支持：
- 创建任务
- 更新状态
- 跟踪进度

```java
TodoWriteTool tool = TodoWriteTool.builder().build();
```

---

## 九、总结

### 核心结论

| 问题 | 答案 |
|-----|------|
| Spring AI Agent Utils 工具库本身收费吗？ | ❌ 不收费（开源免费） |
| 工具执行会额外花钱吗？ | ⚠️ 取决于工具类型 |
| 工具调用会消耗 Token 吗？ | ✅ 会（工具定义 + 结果） |
| 如何避免费用失控？ | 优先使用本地工具、监控 Token |

### 对比分析

| 方案 | 优点 | 缺点 | 适用场景 |
|-----|------|------|---------|
| DashScope 内置工具 | 零代码、服务端执行 | 依赖阿里云、灵活性低 | 快速验证 |
| Spring AI Agent Utils | 功能丰富、可扩展、开源 | 部分需 API Key | 生产级应用 |
| 自定义 @Tool | 完全可控、贴合业务 | 需自行开发维护 | 业务特定需求 |

### 调味品项目建议

1. **推荐引入**: FileSystemTools、ShellTools、GrepTool、GlobTool（免费实用）
2. **可选引入**: TodoWriteTool（任务管理场景）
3. **不建议引入**: BraveWebSearchTool（已有百炼联网搜索）、TaskTool（用 SupervisorAgent 替代）

---

## 十、参考资料

- [Spring AI Agent Utils GitHub](https://github.com/spring-ai-community/spring-ai-agent-utils)
- [Spring AI Agent Utils 文档](https://spring-ai-community.github.io/spring-ai-agent-utils/)
- [Spring AI 官方文档](https://docs.spring.io/spring-ai/reference/)
