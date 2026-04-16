# Claude Code 源码多维架构分析

## 项目概述

该项目是 **Claude Code** — Anthropic 官方的 AI 编码助手 CLI 工具。基于 TypeScript 构建，运行在 Bun 运行时上，核心功能是将 Claude LLM 与本地开发环境深度集成，提供代码编写、调试、文件操作、命令执行等能力。

---

## 一、设计哲学：单 Agent 闭环 + 可选多 Agent 协作的混合模式

### 1.1 核心架构定位

该项目采用 **以单 Agent 闭环为基座，通过 Coordinator 模式提升为可选多 Agent 协作** 的混合架构。

```mermaid
graph TB
    subgraph "默认模式：单 Agent 闭环"
        User[用户输入] --> QE["QueryEngine<br/>(会话管理器)"]
        QE --> QL["queryLoop()<br/>(核心 ReAct 循环)"]
        QL --> LLM["Claude API<br/>(模型推理)"]
        LLM --> TJ["Tool 判断<br/>(stop_reason=tool_use?)"]
        TJ -->|有 tool_use| TO["工具编排层<br/>StreamingToolExecutor"]
        TO --> QL
        TJ -->|无 tool_use| RES[返回结果]
    end

    subgraph "Coordinator 模式：多 Agent 协作"
        CO["Coordinator Agent<br/>(协调者)"] --> WK1["Worker Agent 1<br/>(研究)"]
        CO --> WK2["Worker Agent 2<br/>(实现)"]
        CO --> WK3["Worker Agent 3<br/>(验证)"]
        WK1 --> |"&lt;task-notification&gt;"| CO
        WK2 --> |"&lt;task-notification&gt;"| CO
        WK3 --> |"&lt;task-notification&gt;"| CO
    end

    style QE fill:#4a90d9,color:#fff
    style CO fill:#e74c3c,color:#fff
```

### 1.2 单 Agent 闭环（默认）

默认运行模式下，系统是一个经典的 **单 Agent 自主循环**：

- [query.ts](file:///Users/pengfyu/workspace/cc/src/query.ts) 中的 `queryLoop()` 是整个系统的心脏
- 循环模式：`用户输入 → LLM 推理 → 判断是否需要 tool_use → 执行工具 → 将结果反馈给 LLM → 继续推理`
- 内建子 Agent（Explore、Plan、Verification、General Purpose）通过 **AgentTool** 作为工具被调用，本质上仍是单 Agent 的 tool_use 调用链

### 1.3 多 Agent 协作（Coordinator 模式）

通过环境变量 `CLAUDE_CODE_COORDINATOR_MODE=1` 启用：

- [coordinatorMode.ts](file:///Users/pengfyu/workspace/cc/src/coordinator/coordinatorMode.ts) 定义了完整的 Coordinator 系统提示
- Coordinator **只拥有 3 个工具**：`AgentTool`（派生 Worker）、`SendMessageTool`（向 Worker 发消息）、`TaskStopTool`（停止 Worker）
- Worker 通过 `<task-notification>` XML 消息向 Coordinator 报告结果
- 支持 **并行 Worker**（研究任务）和 **串行 Worker**（写操作任务）

### 1.4 核心设计模式：ReAct Loop（推理+行动循环）

该项目的核心设计模式是 **ReAct（Reasoning + Acting）**，具体体现为：

| 阶段 | 实现位置 | 说明 |
|------|---------|------|
| **Reasoning** | Claude API 推理 | 模型根据上下文决定下一步动作 |
| **Acting** | `StreamingToolExecutor` | 流式执行工具调用并收集结果 |
| **Observation** | `tool_result` 消息 | 将工具执行结果作为 observation 反馈 |
| **Loop Control** | `query.ts:queryLoop()` | `while(true)` 循环，直到模型不再请求 tool_use |

> [!IMPORTANT]
> 该项目 **不是** Plan-and-Solve 模式（没有预先生成完整计划后执行），也 **不是** 纯 Reflective 模式（没有独立的自我反思步骤）。但它包含反思特性：`autoCompact`（上下文压缩）可以视为一种隐式的上下文反思，`stopHooks`/`postSamplingHooks` 是显式的后处理反思入口。

---

## 二、技术栈拓扑

```mermaid
graph LR
    subgraph "运行时层"
        BUN["Bun Runtime<br/>(JS/TS 运行时)"]
        INK["Ink / React<br/>(终端 UI 框架)"]
    end

    subgraph "LLM 层"
        SDK["@anthropic-ai/sdk<br/>(官方 SDK)"]
        CLAUDE["Claude API<br/>(消息流式接口)"]
    end

    subgraph "工具协议层"
        MCP["@modelcontextprotocol/sdk<br/>(MCP 协议)"]
        LSP["LSP Client<br/>(代码智能)"]
    end

    subgraph "状态/存储层"
        FS["文件系统<br/>(JSONL 会话存储)"]
        MEM["CLAUDE.md<br/>(项目记忆)"]
        CACHE["LRU FileStateCache<br/>(文件状态缓存)"]
    end

    subgraph "构建/特性管理"
        BF["bun:bundle feature()<br/>(编译期 DCE)"]
        GB["GrowthBook/Statsig<br/>(特性开关)"]
    end

    BUN --> SDK
    SDK --> CLAUDE
    BUN --> MCP
    BUN --> INK
    BUN --> FS
    BUN --> CACHE
    BF --> BUN
    GB --> BUN
```

### 2.1 核心依赖项详解

| 层级 | 技术 | 用途 |
|------|------|------|
| **LLM 编排** | `@anthropic-ai/sdk` (原生 SDK) | 直接对接 Claude API，**不使用 LangChain/LlamaIndex** |
| **运行时** | `Bun` | 替代 Node.js 的高性能 JS/TS 运行时 |
| **终端 UI** | `Ink` (React for CLI) | 基于 React 的终端渲染框架 |
| **Schema 校验** | `zod/v4` | 工具输入参数的运行时类型校验 |
| **工具协议** | `@modelcontextprotocol/sdk` (MCP) | 标准化外部工具集成协议 |
| **代码智能** | LSP Client | 语言服务器协议，提供代码导航 |
| **特性管理** | `bun:bundle` `feature()` | **编译期**死代码消除 (DCE)，特性开关 |
| **实验管理** | GrowthBook (Statsig 兼容) | 运行时 A/B 测试 & 特性门控 |

> [!NOTE]
> **无向量数据库** — 该项目完全不使用向量检索。记忆和上下文管理基于 **LLM 摘要压缩（compact）** 而非 RAG。
> 
> **无任务队列** — Agent 之间通过 `AsyncGenerator` yield 消息流通信，无需中间件。Worker 完成后通过 `<task-notification>` XML 格式即时通知 Coordinator。

### 2.2 通信协议

| 通信场景 | 协议 | 具体实现 |
|---------|------|---------|
| CLI ↔ Claude API | HTTP/SSE (流式) | `@anthropic-ai/sdk` Beta 消息 API |
| CLI ↔ MCP Server | stdio / HTTP+SSE / WS | `@modelcontextprotocol/sdk` |
| CLI ↔ LSP Server | stdio JSON-RPC | 自定义 LSP Client |
| 主 Agent ↔ 子 Agent | 进程内 AsyncGenerator | `runAgent()` → `query()` 递归调用 |
| 远程控制 (Bridge) | WebSocket | `replBridge*` 系列状态控制 |

---

## 三、模块解耦分析：三层抽象架构

```mermaid
graph TB
    subgraph "🧠 LLM 调用层 (API Layer)"
        CLAUDE_TS["claude.ts<br/>(3420 行)"]
        RETRY["withRetry.ts<br/>(重试/降级逻辑)"]
        FALLBACK["模型降级<br/>(FallbackTriggeredError)"]
        CACHE_BP["promptCacheBreakDetection.ts<br/>(缓存命中优化)"]
    end

    subgraph "🔧 工具执行层 (Tool Layer)"
        TOOL_DEF["Tool.ts<br/>(工具抽象接口)"]
        STREAM_EX["StreamingToolExecutor.ts<br/>(流式并行执行器)"]
        EXEC["toolExecution.ts<br/>(单工具执行+权限)"]
        HOOKS["toolHooks.ts<br/>(3 阶段钩子 Pipeline)"]
        MCP_C["MCP Client<br/>(外部工具集成)"]
    end

    subgraph "💾 存储/状态层 (State Layer)"
        APPSTATE["AppState<br/>(570 行状态树)"]
        SESSION["sessionStorage.ts<br/>(JSONL 持久化)"]
        COMPACT["compact.ts<br/>(5 级上下文压缩)"]
        FILE_CACHE["fileStateCache.ts<br/>(文件内容 LRU)"]
        HISTORY["history.ts<br/>(命令历史 JSONL)"]
    end

    CLAUDE_TS --> TOOL_DEF
    STREAM_EX --> EXEC
    EXEC --> TOOL_DEF
    EXEC --> HOOKS
    COMPACT --> CLAUDE_TS
    APPSTATE --> SESSION
    TOOL_DEF --> MCP_C

    style CLAUDE_TS fill:#e74c3c,color:#fff
    style TOOL_DEF fill:#2ecc71,color:#fff
    style APPSTATE fill:#3498db,color:#fff
```

### 3.1 LLM 调用层 — 深度解析

**核心文件**：[claude.ts](file:///Users/pengfyu/workspace/cc/src/services/api/claude.ts)（3420 行，系统最大文件之一）

**职责隔离**：

| 子模块 | 职责 |
|--------|------|
| `queryModel()` | 构建 API 请求参数、工具 Schema 序列化 |
| `queryModelWithStreaming()` | SSE 流式响应处理，逐 `content_block` 解析 |
| `getCacheControl()` | Prompt 缓存分层策略（ephemeral / 1h TTL / global） |
| `toolToAPISchema()` | Zod → JSON Schema 转换（40+ 工具定义序列化） |
| 思考模式(Thinking) | disabled / enabled / adaptive 三种模式管理 |
| `task_budget` | 任务预算注入，让模型自主控制 agentic 轮次节奏 |

**关键设计决策**：

- **无中间抽象** — 直接使用 `@anthropic-ai/sdk`，不引入 LangChain 等编排框架，避免框架抽象税
- **流式优先** — 所有 API 交互基于 `AsyncGenerator`，逐 block 流式 yield
- **Prompt Cache 深度优化** — 支持 1h TTL、cache break 检测、cache editing（微压缩），最大化已缓存前缀复用
- **模型降级** — `FallbackTriggeredError` 实现了高负载时的自动模型降级（如 Sonnet → Opus 切换）

---

### 3.2 工具执行层 — 深度解析

这是架构中 **最精巧的解耦设计**，体现了对 Agent 工具调用的极致工程化。

#### 3.2.1 Tool 接口抽象

[Tool.ts](file:///Users/pengfyu/workspace/cc/src/Tool.ts)（793 行）定义了统一的 `Tool` 接口：

```typescript
// 简化表示
export type Tool<Input, Output, P> = {
  name: string
  call(args, context, canUseTool, parentMessage, onProgress): Promise<ToolResult<Output>>
  inputSchema: Input                    // Zod v4 schema
  checkPermissions(input, context): Promise<PermissionResult>
  isConcurrencySafe(input): boolean     // 并发安全标记 — 核心调度依据
  isReadOnly(input): boolean            // 只读标记
  isDestructive?(input): boolean        // 破坏性标记
  prompt(options): Promise<string>      // 动态提示词生成
  validateInput?(input, context): Promise<ValidationResult>
  interruptBehavior?(): 'cancel' | 'block'  // 用户中断行为
  backfillObservableInput?(input): void     // 钩子可观测输入回填
  getToolUseSummary?(input): string         // 工具使用摘要
}
```

#### 3.2.2 三层工具调度架构

```mermaid
sequenceDiagram
    participant M as Model (Streaming SSE)
    participant SE as StreamingToolExecutor
    participant TE as toolExecution.runToolUse()
    participant H as toolHooks Pipeline
    participant T as Tool.call()

    Note over M,SE: 第一层：流式编排
    M->>SE: content_block_stop (tool_use_A)
    SE->>SE: isConcurrencySafe(A)? → true
    SE->>TE: 立即开始执行 A (不等 stream 结束)
    M->>SE: content_block_stop (tool_use_B)
    SE->>SE: isConcurrencySafe(B)? → true
    SE->>TE: 并行执行 B
    Note over M: Model 仍在 streaming...

    Note over TE,T: 第二层：单工具执行管线
    TE->>TE: 1. Zod schema 校验
    TE->>TE: 2. validateInput() 自定义校验
    TE->>H: 3. PreToolUse hooks
    H-->>TE: hookPermissionResult (allow/ask/deny)
    TE->>TE: 4. 权限决策 (canUseTool)
    TE->>T: 5. Tool.call() 实际执行
    T-->>TE: tool_result
    TE->>H: 6. PostToolUse hooks
    H-->>TE: 附加上下文/阻止继续
    TE-->>SE: yield MessageUpdate

    Note over M,SE: 第三层：结果收集
    M->>SE: message_stop
    SE-->>M: yield 有序结果 (按接收顺序)
```

> [!TIP]
> `StreamingToolExecutor` 的核心创新在于 **Model Token 输出 ↔ 工具执行** 的时间重叠。当 Model 还在输出后续 token 时，已完成解析的 tool_use block 就开始执行了。对于常见的 "读文件 A → 读文件 B → 读文件 C" 场景，三个读操作并行执行，延迟约等于单个最慢的读操作。

#### 3.2.3 内建 Agent 子系统

内建 Agent 通过 `AgentTool` 统一管理，本质是 **带限制的子 query loop**：

| Agent | 模型 | 工具限制 | 用途 |
|-------|------|---------|------|
| **Explore** | Haiku (外部) / inherit (内部) | 只读工具（Bash 只允许 ls/git/cat 等）| 代码搜索检索 |
| **Plan** | Haiku / inherit | 只读 + 计划输出 | 任务规划 |
| **GeneralPurpose** | inherit | 完整工具集 | 通用子任务 |
| **Verification** | 实验特性 | 可配置 | 验证执行结果 |
| **ClaudeCodeGuide** | inherit | 可配置 | 使用指南 |
| **StatuslineSetup** | inherit | 可配置 | 状态栏配置 |

每个子 Agent 通过 [runAgent.ts](file:///Users/pengfyu/workspace/cc/src/tools/AgentTool/runAgent.ts)（974 行）启动一个独立的 `query()` 循环：

```mermaid
graph TD
    PA[主 Agent query loop] -->|"tool_use: Agent(Explore)"| RA["runAgent()"]
    RA --> FK["createSubagentContext()"]
    FK --> CQ["子 query loop"]
    CQ --> |tool_result 汇总| PA
    
    subgraph "子 Agent 隔离策略"
        ISO1["独立 AbortController (异步Agent)"]
        ISO2["独立 FileStateCache (LRU)"]
        ISO3["独立 MCP Server 生命周期"]
        ISO4["可选 omitClaudeMd 减少 token"]
        ISO5["可选 omitGitStatus 减少 token"]
    end
    
    FK --> ISO1
    FK --> ISO2
    FK --> ISO3
    FK --> ISO4
    FK --> ISO5
```

> [!NOTE]
> **子 Agent 的 Prompt Cache 优化** — Explore/Plan Agent 会主动跳过 `CLAUDE.md`（项目记忆）和 `gitStatus`（stale 的 git 状态），节省约 5-15 Gtok/周。这是一个精算级别的 token 成本优化决策。

#### 3.2.4 工具钩子 Pipeline

[toolHooks.ts](file:///Users/pengfyu/workspace/cc/src/services/tools/toolHooks.ts)（651 行）实现了一个完整的 **3 阶段钩子管线**：

```
┌─────────────────────────────────────────────────────────────┐
│  PreToolUse Hooks                                           │
│  ┌─────────────────────────────────────────────────────────┐│
│  │ → 可 allow/ask/deny 工具执行                            ││
│  │ → 可修改工具输入 (updatedInput)                         ││
│  │ → 可注入额外上下文 (additionalContexts)                 ││
│  │ → 可阻止继续执行 (preventContinuation)                  ││
│  │ → deny 规则仍覆盖 hook allow (安全兜底: inc-4788)       ││
│  └─────────────────────────────────────────────────────────┘│
│                           ↓                                 │
│  Tool.call() — 实际工具执行                                 │
│                           ↓                                 │
│  PostToolUse Hooks / PostToolUseFailure Hooks                │
│  ┌─────────────────────────────────────────────────────────┐│
│  │ → 可修改 MCP 工具输出 (updatedMCPToolOutput)            ││
│  │ → 可注入额外上下文                                      ││
│  │ → 可阻止模型继续推理 (preventContinuation)              ││
│  │ → 可发出阻止错误 (blockingError)                        ││
│  └─────────────────────────────────────────────────────────┘│
└─────────────────────────────────────────────────────────────┘
```

**关键安全设计**：Hook 的 `allow` 决策 **不能** 覆盖 `settings.json` 中的 `deny/ask` 规则（`resolveHookPermissionDecision` 中显式实现），这是一个 defense-in-depth 安全模式。

---

### 3.3 存储/状态层 — 深度解析

#### 3.3.1 全局状态树 AppState

[AppStateStore.ts](file:///Users/pengfyu/workspace/cc/src/state/AppStateStore.ts)（570 行）定义了一个 **巨型单一状态树**，使用自研的 `createStore<AppState>()` 实现（类 Zustand 模式）：

```mermaid
graph TD
    AS["AppState (570 行)"]
    AS --> TP["toolPermissionContext<br/>(权限规则+模式)"]
    AS --> MCP_S["mcp<br/>(clients, tools, commands, resources)"]
    AS --> P["plugins<br/>(enabled, disabled, errors)"]
    AS --> T["tasks<br/>(Agent 任务状态)"]
    AS --> SP["speculation<br/>(推测执行状态)"]
    AS --> FH["fileHistory<br/>(文件修改快照)"]
    AS --> ATTR["attribution<br/>(commit 归因)"]
    AS --> HOOKS_S["sessionHooks<br/>(会话级钩子注册)"]
    AS --> BRIDGE["replBridge*<br/>(远程控制状态)"]
    AS --> CU["computerUseMcpState<br/>(计算机使用 MCP)"]
    AS --> TEAM["teamContext<br/>(Swarm 团队协作)"]
    
    style AS fill:#3498db,color:#fff
```

> [!WARNING]
> AppState 已经膨胀到约 **90+ 个顶层属性**。它混合了 UI 状态（`expandedView`、`footerSelection`）、业务状态（`tasks`、`plugins`）、和通信状态（`replBridge*`）。这是一个潜在的维护风险。

#### 3.3.2 5 级上下文管理策略

系统通过 **5 级梯度方案** 来解决长对话的 token 爆炸问题，这是整个架构中复杂度最高的子系统：

````carousel
```
┌─────────────────────────────────────────────────────────────┐
│ Level 1: Snip Compact (裁剪)                                │
│ ─────────────────────────                                   │
│ 触发: 对话超过内存阈值                                       │
│ 策略: 直接丢弃最旧对话轮次                                   │
│ 成本: 零 API 调用                                            │
│ 损失: 高（完全丢失旧上下文）                                 │
└─────────────────────────────────────────────────────────────┘
```
<!-- slide -->
```
┌─────────────────────────────────────────────────────────────┐
│ Level 2: Context Collapse (折叠)                             │
│ ─────────────────────────────                                │
│ 触发: 中间轮次的工具结果过大                                  │
│ 策略: 将大工具结果折叠为摘要标记                              │
│ 成本: 低（客户端处理）                                       │
│ 损失: 中（保留结构，丢失细节）                                │
└─────────────────────────────────────────────────────────────┘
```
<!-- slide -->
```
┌─────────────────────────────────────────────────────────────┐
│ Level 3: Micro Compact (微压缩)                              │
│ ─────────────────────────────                                │
│ 触发: 每轮自动检测可修剪的工具结果                            │
│ 策略: 利用 API 的 cache_editing 功能                         │
│      (直接编辑已缓存的 prompt 前缀)                          │
│ 成本: 极低（无额外 API 调用，利用 cache 接口）               │
│ 损失: 低（仅修剪已被后续覆盖的文件内容等）                   │
└─────────────────────────────────────────────────────────────┘
```
<!-- slide -->
```
┌─────────────────────────────────────────────────────────────┐
│ Level 4: Auto Compact (自动全量压缩)                         │
│ ─────────────────────────────────                            │
│ 触发: shouldAutoCompact() — token 超阈值                     │
│ 策略: LLM 自我调用生成全会话摘要                             │
│      支持 forked-agent 路径复用 prompt cache                 │
│ 成本: 高（一次完整 API 调用）                                │
│ 损失: 低（LLM 高质量摘要）                                   │
│ 后处理: 重注入文件附件、Plan、Skill、MCP 指令                │
└─────────────────────────────────────────────────────────────┘
```
<!-- slide -->
```
┌─────────────────────────────────────────────────────────────┐
│ Level 5: Reactive Compact (响应式压缩)                       │
│ ─────────────────────────────────                            │
│ 触发: API 返回 prompt-too-long 错误                          │
│ 策略: 拦截错误 → 自动触发 compact → 重试请求                 │
│      支持 truncateHeadForPTLRetry 分组丢弃重试              │
│ 成本: 高（需先失败再压缩重试）                               │
│ 损失: 按需（尽可能保留最近上下文）                           │
└─────────────────────────────────────────────────────────────┘
```
````

[compact.ts](file:///Users/pengfyu/workspace/cc/src/services/compact/compact.ts)（1706 行）是整个压缩系统的核心，其 `compactConversation()` 函数执行流程：

1. **PreCompact Hooks** → 收集自定义压缩指令
2. **stripImagesFromMessages** → 剥离图像减少压缩输入
3. **streamCompactSummary** → 调用 LLM 生成摘要（支持 forked-agent prompt cache 共享）
4. **PTL 重试循环** → 如果压缩请求本身 prompt-too-long，分组丢弃旧消息重试（最多 3 次）
5. **清理 readFileState 缓存**
6. **重建后续附件** → 文件、Plan、Skill、MCP 指令等全部重注入
7. **PostCompact Hooks** → 后处理
8. **记录 telemetry** → `tengu_compact` 事件

#### 3.3.3 会话持久化

| 组件 | 格式 | 说明 |
|------|------|------|
| **会话对话** | JSONL (追加写) | `sessionStorage.ts` — 按消息追加，支持 `recordSidechainTranscript`（子 Agent） |
| **命令历史** | JSONL (全局文件) | [history.ts](file:///Users/pengfyu/workspace/cc/src/history.ts) — 支持跨 session 去重、粘贴内容 hash 引用 |
| **大粘贴** | 独立文件 (hash 命名) | `pasteStore.ts` — 超过 1024 字符的粘贴内容外部存储 |
| **Agent 元数据** | JSON | `writeAgentMetadata()` — 记录 agentType、worktreePath 等 |
| **项目记忆** | Markdown | `CLAUDE.md` — 开发者手动维护的项目上下文 |

---

## 四、权限系统架构

权限系统是该项目的一个 **关键安全子系统**，采用多层决策链设计：

```mermaid
graph TD
    TC["Tool Call 请求"] --> HOOK["PreToolUse Hook<br/>(allow / ask / deny)"]
    HOOK -->|allow| RBC["checkRuleBasedPermissions<br/>(settings.json 规则)"]
    HOOK -->|deny| DENY["❌ 拒绝执行"]
    HOOK -->|ask| CUT["canUseTool<br/>(交互式确认)"]
    RBC -->|null (无规则匹配)| PASS["✅ 通过"]
    RBC -->|deny| DENY
    RBC -->|ask| CUT
    CUT -->|allow| PASS
    CUT -->|deny| DENY
    
    subgraph "权限模式 (PermissionMode)"
        PM1["default — 每次询问"]
        PM2["plan — 规划模式"]
        PM3["acceptEdits — 自动接受编辑"]
        PM4["bypassPermissions — 绕过所有权限"]
        PM5["auto — 分类器自动决策"]
    end
```

> [!IMPORTANT]
> **安全不变量**：即使 PreToolUse Hook 返回 `allow`，`settings.json` 中配置的 `deny` 规则仍然可以覆盖该决策。这是通过 `resolveHookPermissionDecision()` 中的显式检查实现的，防止恶意或错误的 Hook 绕过管理员安全策略。

---

## 五、MCP (Model Context Protocol) 集成

MCP 模块位于 [services/mcp/](file:///Users/pengfyu/workspace/cc/src/services/mcp)（23 个文件，总计约 400KB），是系统外部工具扩展的核心：

| 文件 | 大小 | 职责 |
|------|------|------|
| `client.ts` | 119KB | MCP 服务器连接、工具获取、RPC 调用 |
| `auth.ts` | 89KB | OAuth 认证流程 |
| `config.ts` | 51KB | MCP 服务器配置解析 |
| `useManageMCPConnections.ts` | 45KB | React Hook — 连接生命周期管理 |
| `channelNotification.ts` | 12.5KB | 频道通知（Telegram/iMessage 等） |
| `channelPermissions.ts` | 9KB | 频道权限管理 |

**Agent 级 MCP 隔离**：[runAgent.ts](file:///Users/pengfyu/workspace/cc/src/tools/AgentTool/runAgent.ts) 中的 `initializeAgentMcpServers()` 为每个子 Agent 创建独立的 MCP 连接，支持通过 frontmatter 声明 Agent 专属 MCP 服务器，Agent 终止时自动清理（仅清理 inline 定义的新连接，不清理共享的父级连接）。

---

## 六、关键架构特征总结

### 6.1 优势

| 特征 | 分析 |
|------|------|
| **零框架依赖** | 不依赖 LangChain/LlamaIndex，直接基于 Anthropic SDK 构建，避免了框架抽象的性能和调试开销 |
| **流式并行执行** | `StreamingToolExecutor` 实现了 LLM 推理与工具执行的时间重叠，显著降低端到端延迟 |
| **编译期特性管理** | `bun:bundle` 的 `feature()` 在编译期完成死代码消除，确保外部构建不包含内部特性代码 |
| **多层上下文管理** | 5 级压缩策略的梯度设计，在 token 成本和信息保留之间取得精细平衡 |
| **Prompt Cache 优化** | 从 1h TTL、cache break 检测、到微压缩的 cache_editing，形成完整的缓存优化体系 |
| **安全纵深防御** | Hook allow 不覆盖 deny 规则、`_simulatedSedEdit` 输入清洗、`siblingAbortController` 隔离 |

### 6.2 技术债务 / 风险

| 问题 | 具体表现 |
|------|---------|
| **巨型文件** | `claude.ts`(3420行)、`compact.ts`(1706行)、`toolExecution.ts`(1746行)、`query.ts`(1730行) |
| **巨型状态树** | `AppState` 包含 90+ 属性，混合 UI/业务/通信状态 |
| **循环依赖** | 多处使用 `require()` 惰性加载打破循环（如 coordinatorMode 注释所述） |
| **上下文管理复杂性** | 5 种压缩策略的交互关系极复杂，`query.ts` 中的状态机有 7+ 个 withhold / continue 位点 |
| **类型安全妥协** | `feature()` 门控限制了条件表达式的位置，导致嵌套和可读性下降 |

### 6.3 架构范式总览

```
┌──────────────────────────────────────────────────────────────┐
│  设计模式: ReAct (Reasoning + Acting) Loop                   │
│  Agent 拓扑: 单Agent闭环 + 可选Coordinator多Agent            │
│  LLM 集成: 原生 SDK (无编排框架)                              │
│  向量存储: 无 (使用LLM摘要替代RAG)                            │
│  任务队列: 无 (AsyncGenerator 进程内消息流)                   │
│  通信协议: HTTP/SSE (API) + stdio/WS (MCP) + WS (Bridge)    │
│  状态管理: 自研 Store<T> (类 Zustand) + JSONL 持久化         │
│  构建特性: 编译期DCE (feature()) + 运行时AB (GrowthBook)      │
│  权限模型: 多层决策链 (Hook → Rule → Interactive)            │
│  上下文策略: 5级梯度压缩 (Snip → Collapse → Micro → Auto → Reactive) │
└──────────────────────────────────────────────────────────────┘
```
