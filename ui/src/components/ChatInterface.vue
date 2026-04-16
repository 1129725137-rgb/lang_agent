<script setup lang="ts">
import { ref, onMounted, nextTick } from 'vue'
import { Send, Bot, User, Loader2, Sparkles } from 'lucide-vue-next'
import { marked } from 'marked'
import DOMPurify from 'dompurify'

// 配置 marked 选项
marked.setOptions({
  gfm: true,              // 启用 GitHub Flavored Markdown
  breaks: true,           // 支持 GFM 换行（单个换行符转为 <br>）
  headerIds: false,       // 不生成标题 ID
  mangle: false,          // 不转义 email
})

interface Message {
  id: string
  role: 'user' | 'assistant'
  content: string
  timestamp: Date
  isStreaming?: boolean
}

const messages = ref<Message[]>([
  {
    id: '1',
    role: 'assistant',
    content: '你好！我是调味品行业销售管理团队专属的 **AI 智能助手**，由公司统一部署并授权接入核心业务系统（OMS、SFA、TPM、ERP）。\n\n我可以协助您实时查询和分析系统中的业务数据。请问今天有什么我可以帮您的？',
    timestamp: new Date()
  }
])

const inputMessage = ref('')
const isTyping = ref(false)
const messagesContainer = ref<HTMLElement | null>(null)

const scrollToBottom = async () => {
  await nextTick()
  if (messagesContainer.value) {
    messagesContainer.value.scrollTop = messagesContainer.value.scrollHeight
  }
}

const renderMarkdown = (content: string) => {
  return DOMPurify.sanitize(marked.parse(content) as string)
}

const sendMessage = async () => {
  if (!inputMessage.value.trim() || isTyping.value) return

  const userMsg = inputMessage.value
  inputMessage.value = ''
  
  // Add user message
  messages.value.push({
    id: Date.now().toString(),
    role: 'user',
    content: userMsg,
    timestamp: new Date()
  })
  
  await scrollToBottom()
  isTyping.value = true

  // Create placeholder for assistant response
  const assistantMsgId = (Date.now() + 1).toString()
  messages.value.push({
    id: assistantMsgId,
    role: 'assistant',
    content: '',
    timestamp: new Date(),
    isStreaming: true
  })
  
  await scrollToBottom()

  try {
    const response = await fetch(`http://localhost:10010/api/agent/chat/stream?message=${encodeURIComponent(userMsg)}&threadId=001`)
    
    if (!response.ok) throw new Error('Network response was not ok')
    if (!response.body) throw new Error('No response body')

    const reader = response.body.getReader()
    const decoder = new TextDecoder('utf-8')
    
    const msgIndex = messages.value.findIndex(m => m.id === assistantMsgId)
    
    // SSE 缓冲区：ReadableStream 的 chunk 边界不一定对齐 SSE 消息边界，
    // 需要用缓冲区累积数据，按 \n\n（双换行）切分完整的 SSE 事件后再解析
    let sseBuffer = ''
    
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      
      sseBuffer += decoder.decode(value, { stream: true })
      
      // 按双换行分割完整的 SSE 事件
      const events = sseBuffer.split('\n\n')
      // 最后一段可能不完整，保留在缓冲区
      sseBuffer = events.pop() || ''
      
      for (const event of events) {
        const lines = event.split('\n')
        // 收集单个 SSE 事件中所有 data: 行
        // SSE 协议规范：同一事件的多个 data: 行应用 \n 连接，这样才能还原 AI 输出中的原始换行符
        const dataLines: string[] = []
        for (const line of lines) {
          if (line.startsWith('data:')) {
            // 去掉 'data:' 前缀（含可能的空格）
            const content = line.startsWith('data: ') ? line.slice(6) : line.slice(5)
            dataLines.push(content)
          }
        }
        if (dataLines.length > 0 && msgIndex !== -1) {
          // 将多个 data: 行用 \n 连接，还原 AI 输出中的换行
          const chunk = dataLines.join('\n')
          if (chunk) {
            messages.value[msgIndex].content += chunk
          }
        }
      }
      
      await scrollToBottom()
    }
    
    // 处理缓冲区中最后剩余的数据
    if (sseBuffer.trim()) {
      const lines = sseBuffer.split('\n')
      const dataLines: string[] = []
      for (const line of lines) {
        if (line.startsWith('data:')) {
          const content = line.startsWith('data: ') ? line.slice(6) : line.slice(5)
          dataLines.push(content)
        }
      }
      if (dataLines.length > 0 && msgIndex !== -1) {
        const chunk = dataLines.join('\n')
        if (chunk) {
          messages.value[msgIndex].content += chunk
        }
      }
    }
  } catch (error) {
    console.error('Error fetching response:', error)
    console.error('Error details:', error.message)
    const msgIndex = messages.value.findIndex(m => m.id === assistantMsgId)
    if (msgIndex !== -1) {
      messages.value[msgIndex].content = '抱歉，系统暂时无法响应您的请求。错误：' + error.message
    }
  } finally {
    const msgIndex = messages.value.findIndex(m => m.id === assistantMsgId)
    if (msgIndex !== -1) {
      messages.value[msgIndex].isStreaming = false
    }
    isTyping.value = false
    await scrollToBottom()
  }
}

onMounted(() => {
  scrollToBottom()
})
</script>

<template>
  <div class="chat-container">
    <div class="chat-interface">
      <!-- Messages Area -->
      <div class="messages-area" ref="messagesContainer">
        <div v-for="msg in messages" :key="msg.id" 
             class="message-row" 
             :class="[msg.role === 'user' ? 'is-user' : 'is-assistant']">
          
          <div v-if="msg.role === 'assistant'" class="avatar-wrapper">
            <div class="avatar assistant-avatar">
              <Bot :size="16" />
            </div>
            <div v-if="msg.isStreaming" class="streaming-dot"></div>
          </div>
          
          <div class="message-body">
            <div class="message-meta">
              <span class="sender-label">{{ msg.role === 'user' ? '你' : 'Condiment AI' }}</span>
              <span class="time-label">{{ msg.timestamp.toLocaleTimeString([], {hour: '2-digit', minute:'2-digit'}) }}</span>
            </div>
            <div class="bubble" :class="[{ 'user-bubble': msg.role === 'user', 'assistant-bubble': msg.role === 'assistant', 'streaming': msg.isStreaming }]">
              <div v-if="msg.content" class="prose markdown-body" v-html="renderMarkdown(msg.content)"></div>
              <div v-else-if="msg.isStreaming" class="typing-dots">
                <span></span><span></span><span></span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Input Area -->
      <div class="input-area">
        <div class="input-box">
          <textarea 
            v-model="inputMessage"
            @keydown.enter.prevent="sendMessage"
            placeholder="输入您的问题，如销售数据、库存、促销..."
            rows="1"
            class="chat-input"
            :disabled="isTyping"
          ></textarea>
          <button 
            @click="sendMessage" 
            class="send-btn"
            :class="{ 'ready': inputMessage.trim().length > 0 && !isTyping }"
            :disabled="!inputMessage.trim() || isTyping"
          >
            <Loader2 v-if="isTyping" class="spin" :size="16" />
            <Send v-else :size="16" />
          </button>
        </div>
        <div class="input-hint">
          <span>Powered by Spring AI Alibaba</span>
          <span>Enter 发送 · Shift+Enter 换行</span>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.chat-container {
  flex: 1;
  display: flex;
  flex-direction: column;
  position: relative;
  height: calc(100vh - 120px);
  z-index: 10;
}

.chat-interface {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--bg-secondary);
  border: 1px solid var(--border-color);
  border-radius: 8px;
  overflow: hidden;
}

/* ===== Messages Area ===== */
.messages-area {
  flex: 1;
  overflow-y: auto;
  padding: 2rem 2rem 1rem;
  display: flex;
  flex-direction: column;
  gap: 1.5rem;
  scroll-behavior: smooth;
}

/* ===== Message Row ===== */
.message-row {
  display: flex;
  gap: 0.75rem;
  max-width: 80%;
  animation: fadeUp 0.25s ease-out;
}

@keyframes fadeUp {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.message-row.is-user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

/* ===== Avatar ===== */
.avatar-wrapper {
  position: relative;
  flex-shrink: 0;
  margin-top: 2rem;
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.assistant-avatar {
  background: var(--accent-color);
  color: #fff;
}

.streaming-dot {
  position: absolute;
  top: -2px;
  right: -2px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #0bdf50;
  border: 2px solid var(--bg-secondary);
}

/* ===== Message Body ===== */
.message-body {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  min-width: 0;
}

.is-user .message-body {
  align-items: flex-end;
}

.message-meta {
  display: flex;
  align-items: baseline;
  gap: 0.5rem;
  padding: 0 0.25rem;
}

.is-user .message-meta {
  flex-direction: row-reverse;
}

.sender-label {
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-secondary);
  letter-spacing: 0.01em;
}

.time-label {
  font-size: 0.65rem;
  color: var(--text-muted);
  font-family: 'SF Mono', 'Consolas', monospace;
}

/* ===== Bubbles ===== */
.bubble {
  padding: 0.875rem 1.125rem;
  border-radius: 8px;
  font-size: 0.9375rem;
  line-height: 1.5;
  transition: border-color 0.2s ease;
}

.assistant-bubble {
  background: var(--bg-tertiary);
  border: 1px solid var(--border-light);
  border-top-left-radius: 2px;
  color: var(--text-primary);
}

.user-bubble {
  background: var(--text-primary);
  border: 1px solid var(--text-primary);
  border-top-right-radius: 2px;
  color: #faf9f6;
}

/* 用户气泡内 Markdown 文字强制覆盖为浅色，防止被全局 text-primary 覆盖 */
.user-bubble :deep(.markdown-body),
.user-bubble :deep(.markdown-body p),
.user-bubble :deep(.markdown-body strong),
.user-bubble :deep(.markdown-body em),
.user-bubble :deep(.markdown-body li),
.user-bubble :deep(.markdown-body h1),
.user-bubble :deep(.markdown-body h2),
.user-bubble :deep(.markdown-body h3),
.user-bubble :deep(.markdown-body h4),
.user-bubble :deep(.markdown-body h5),
.user-bubble :deep(.markdown-body h6) {
  color: #faf9f6;
}

.bubble.streaming {
  border-color: var(--accent-color);
  box-shadow: 0 0 0 1px var(--accent-light);
}

/* ===== Typing Dots ===== */
.typing-dots {
  display: flex;
  gap: 4px;
  padding: 0.5rem 0;
}

.typing-dots span {
  width: 5px;
  height: 5px;
  background-color: var(--accent-color);
  border-radius: 50%;
  animation: dotBounce 1.4s infinite ease-in-out both;
}

.typing-dots span:nth-child(1) { animation-delay: -0.32s; }
.typing-dots span:nth-child(2) { animation-delay: -0.16s; }

@keyframes dotBounce {
  0%, 80%, 100% { transform: scale(0); opacity: 0.3; }
  40% { transform: scale(1); opacity: 1; }
}

/* ===== Input Area ===== */
.input-area {
  padding: 1rem 1.5rem 1.25rem;
  background: var(--bg-secondary);
  border-top: 1px solid var(--border-color);
}

.input-box {
  position: relative;
  display: flex;
  align-items: flex-end;
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: 6px;
  padding: 0.5rem;
  transition: border-color 0.15s ease, box-shadow 0.15s ease;
}

.input-box:focus-within {
  border-color: var(--text-primary);
  box-shadow: none;
}

.chat-input {
  flex: 1;
  background: transparent;
  border: none;
  color: var(--text-primary);
  font-family: inherit;
  font-size: 0.9375rem;
  padding: 0.5rem 0.5rem;
  resize: none;
  outline: none;
  min-height: 24px;
  max-height: 200px;
  line-height: 1.5;
}

.chat-input::placeholder {
  color: var(--text-muted);
}

.send-btn {
  background: var(--bg-tertiary);
  border: 1px solid var(--border-color);
  color: var(--text-muted);
  width: 36px;
  height: 36px;
  border-radius: 4px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.15s ease;
  margin-left: 0.25rem;
  flex-shrink: 0;
}

.send-btn.ready {
  background: var(--accent-color);
  border-color: var(--accent-color);
  color: #fff;
}

.send-btn.ready:hover {
  background: var(--accent-hover);
  border-color: var(--accent-hover);
  transform: scale(1.05);
}

.send-btn.ready:active {
  transform: scale(0.95);
}

.send-btn:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.spin {
  animation: spin 0.8s linear infinite;
}

@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.input-hint {
  display: flex;
  justify-content: space-between;
  padding: 0.5rem 0.25rem 0;
  font-size: 0.65rem;
  color: var(--text-muted);
  font-family: 'SF Mono', 'Consolas', monospace;
  letter-spacing: 0.02em;
}

/* Markdown overrides */
:deep(.markdown-body) {
  color: var(--text-primary);
  line-height: 1.6;
  font-size: 0.9375rem;
}

:deep(.markdown-body p) {
  margin-bottom: 0.875em;
  line-height: 1.7;
}

:deep(.markdown-body p:last-child) {
  margin-bottom: 0;
}

:deep(.markdown-body strong) {
  color: var(--text-primary);
  font-weight: 600;
}

:deep(.markdown-body em) {
  font-style: italic;
}

:deep(.markdown-body h1),
:deep(.markdown-body h2),
:deep(.markdown-body h3),
:deep(.markdown-body h4),
:deep(.markdown-body h5),
:deep(.markdown-body h6) {
  margin-top: 1.5em;
  margin-bottom: 0.75em;
  font-weight: 600;
  line-height: 1.3;
  color: var(--text-primary);
}

:deep(.markdown-body h1) { font-size: 1.5em; }
:deep(.markdown-body h2) { font-size: 1.3em; }
:deep(.markdown-body h3) { font-size: 1.15em; }

:deep(.markdown-body ul),
:deep(.markdown-body ol) {
  margin-left: 1.5em;
  margin-bottom: 1em;
  padding-left: 0;
}

:deep(.markdown-body li) {
  margin-bottom: 0.5em;
  line-height: 1.6;
}

:deep(.markdown-body li:last-child) {
  margin-bottom: 0;
}

:deep(.markdown-body table) {
  width: 100%;
  border-collapse: collapse;
  margin: 1em 0;
  font-size: 0.875rem;
  overflow-x: auto;
  display: block;
}

:deep(.markdown-body table thead) {
  background-color: var(--bg-tertiary);
}

:deep(.markdown-body table th),
:deep(.markdown-body table td) {
  border: 1px solid var(--border-color);
  padding: 0.625em 0.875em;
  text-align: left;
  line-height: 1.5;
}

:deep(.markdown-body table th) {
  font-weight: 600;
  color: var(--text-primary);
}

:deep(.markdown-body table td) {
  color: var(--text-secondary);
}

:deep(.markdown-body table tbody tr:nth-child(even)) {
  background-color: var(--bg-tertiary);
}

:deep(.markdown-body code) {
  background-color: var(--bg-tertiary);
  padding: 0.2em 0.4em;
  border-radius: 4px;
  font-family: 'SF Mono', 'Fira Code', 'Consolas', monospace;
  font-size: 0.85em;
  color: var(--accent-color);
}

:deep(.markdown-body pre) {
  background-color: #1e1e1e !important;
  border: 1px solid var(--border-color);
  border-radius: 8px;
  padding: 1em;
  overflow-x: auto;
  margin: 1em 0;
}

:deep(.markdown-body pre code) {
  background-color: transparent;
  padding: 0;
  color: #e0e0e0;
  font-size: 0.85em;
  line-height: 1.5;
}

:deep(.markdown-body blockquote) {
  border-left: 4px solid var(--accent-color);
  padding-left: 1em;
  margin: 1em 0;
  color: var(--text-secondary);
  font-style: italic;
}

:deep(.markdown-body a) {
  color: var(--accent-color);
  text-decoration: none;
  border-bottom: 1px solid transparent;
  transition: border-color 0.2s;
}

:deep(.markdown-body a:hover) {
  border-color: var(--accent-color);
}

:deep(.markdown-body hr) {
  border: none;
  border-top: 1px solid var(--border-color);
  margin: 1.5em 0;
}

/* ===== Responsive ===== */
@media (max-width: 768px) {
  .chat-container {
    height: calc(100vh - 80px);
  }
  .messages-area {
    padding: 1.25rem 1rem 0.75rem;
  }
  .message-row {
    max-width: 92%;
  }
  .input-area {
    padding: 0.75rem 1rem 1rem;
  }
  .input-hint span:last-child {
    display: none;
  }
}
</style>
