<script setup lang="ts">
import { ref, onMounted, nextTick } from 'vue'
import { Send, Bot, User, Loader2, Sparkles } from 'lucide-vue-next'
import { marked } from 'marked'
import DOMPurify from 'dompurify'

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
    content: '我是调味品行业销售管理团队专属的 **AI 智能助手**，由公司统一部署并授权接入核心业务系统（OMS、SFA、TPM、ERP）。\n\n我可以协助您实时查询和分析系统中的业务数据。请问今天有什么我可以帮您的？',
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
    
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      
      const chunk = decoder.decode(value, { stream: true })
      
      // 解析 SSE 格式: data: xxx
      const lines = chunk.split('\n')
      for (const line of lines) {
        if (line.startsWith('data:')) {
          const content = line.substring(5).trim()
          if (content && msgIndex !== -1) {
            messages.value[msgIndex].content += content
          }
        }
      }
      
      await scrollToBottom()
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
             class="message-wrapper" 
             :class="[msg.role === 'user' ? 'is-user' : 'is-assistant']">
          
          <div class="avatar-container">
            <div class="avatar" :class="msg.role">
              <User v-if="msg.role === 'user'" :size="18" />
              <Bot v-else :size="18" />
            </div>
            <div v-if="msg.role === 'assistant' && msg.isStreaming" class="streaming-indicator">
              <div class="pulse-ring"></div>
            </div>
          </div>
          
          <div class="message-content">
            <div class="message-header">
              <span class="sender-name">{{ msg.role === 'user' ? 'You' : 'Condiment AI' }}</span>
              <span class="timestamp">{{ msg.timestamp.toLocaleTimeString([], {hour: '2-digit', minute:'2-digit'}) }}</span>
            </div>
            <div class="message-bubble" :class="{ 'streaming': msg.isStreaming }">
              <div v-if="msg.content" class="prose markdown-body" v-html="renderMarkdown(msg.content)"></div>
              <div v-else-if="msg.isStreaming" class="typing-indicator">
                <span></span><span></span><span></span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Input Area -->
      <div class="input-area">
        <div class="input-wrapper">
          <div class="input-decorations">
            <Sparkles class="sparkle-icon" :size="16" />
          </div>
          <textarea 
            v-model="inputMessage"
            @keydown.enter.prevent="sendMessage"
            placeholder="Ask about sales data, inventory, or promotions..."
            rows="1"
            class="chat-input"
            :disabled="isTyping"
          ></textarea>
          <button 
            @click="sendMessage" 
            class="send-button"
            :class="{ 'active': inputMessage.trim().length > 0 && !isTyping }"
            :disabled="!inputMessage.trim() || isTyping"
          >
            <Loader2 v-if="isTyping" class="spinner" :size="18" />
            <Send v-else :size="18" />
          </button>
        </div>
        <div class="input-footer">
          <span>Powered by Spring AI Alibaba</span>
          <span>Press Enter to send, Shift+Enter for new line</span>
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
  height: calc(100vh - 140px);
  z-index: 10;
}

.chat-interface {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: rgba(18, 18, 18, 0.6);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border: 1px solid rgba(255, 255, 255, 0.05);
  border-radius: 24px;
  box-shadow: 0 30px 60px rgba(0, 0, 0, 0.4),
              inset 0 1px 0 rgba(255, 255, 255, 0.1);
  overflow: hidden;
}

.messages-area {
  flex: 1;
  overflow-y: auto;
  padding: 2rem;
  display: flex;
  flex-direction: column;
  gap: 2rem;
  scroll-behavior: smooth;
}

.message-wrapper {
  display: flex;
  gap: 1.5rem;
  max-width: 85%;
  animation: slideIn 0.3s ease-out forwards;
}

@keyframes slideIn {
  from { opacity: 0; transform: translateY(20px); }
  to { opacity: 1; transform: translateY(0); }
}

.message-wrapper.is-user {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.avatar-container {
  position: relative;
  flex-shrink: 0;
}

.avatar {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  z-index: 2;
  position: relative;
}

.avatar.assistant {
  background: linear-gradient(135deg, #1a1a1a, #2a2a2a);
  border: 1px solid var(--border-color);
  color: var(--accent-color);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.2);
}

.avatar.user {
  background: linear-gradient(135deg, #2a2a2a, #3a3a3a);
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.streaming-indicator {
  position: absolute;
  top: -5px;
  left: -5px;
  right: -5px;
  bottom: -5px;
  border-radius: 16px;
  z-index: 1;
}

.pulse-ring {
  width: 100%;
  height: 100%;
  border-radius: inherit;
  border: 2px solid var(--accent-color);
  animation: pulse 1.5s cubic-bezier(0.215, 0.61, 0.355, 1) infinite;
  opacity: 0;
}

@keyframes pulse {
  0% { transform: scale(0.9); opacity: 0.5; }
  100% { transform: scale(1.3); opacity: 0; }
}

.message-content {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  min-width: 0;
}

.is-user .message-content {
  align-items: flex-end;
}

.message-header {
  display: flex;
  align-items: baseline;
  gap: 0.75rem;
  padding: 0 0.5rem;
}

.is-user .message-header {
  flex-direction: row-reverse;
}

.sender-name {
  font-size: 0.85rem;
  font-weight: 600;
  color: var(--text-primary);
  letter-spacing: 0.02em;
}

.timestamp {
  font-size: 0.75rem;
  color: var(--text-secondary);
  font-family: 'Fira Code', monospace;
}

.message-bubble {
  padding: 1.25rem 1.5rem;
  border-radius: 16px;
  font-size: 0.95rem;
  line-height: 1.6;
  position: relative;
  transition: all 0.3s ease;
}

.is-assistant .message-bubble {
  background: rgba(255, 255, 255, 0.02);
  border: 1px solid rgba(255, 255, 255, 0.05);
  border-top-left-radius: 4px;
  color: var(--text-primary);
}

.is-user .message-bubble {
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-top-right-radius: 4px;
  color: #fff;
}

.message-bubble.streaming {
  border-color: rgba(0, 255, 157, 0.3);
  box-shadow: 0 0 20px rgba(0, 255, 157, 0.05);
}

.typing-indicator {
  display: flex;
  gap: 4px;
  padding: 0.5rem 0;
}

.typing-indicator span {
  width: 6px;
  height: 6px;
  background-color: var(--accent-color);
  border-radius: 50%;
  animation: bounce 1.4s infinite ease-in-out both;
}

.typing-indicator span:nth-child(1) { animation-delay: -0.32s; }
.typing-indicator span:nth-child(2) { animation-delay: -0.16s; }

@keyframes bounce {
  0%, 80%, 100% { transform: scale(0); opacity: 0.3; }
  40% { transform: scale(1); opacity: 1; }
}

/* Input Area Styles */
.input-area {
  padding: 1.5rem 2rem;
  background: rgba(10, 10, 10, 0.8);
  border-top: 1px solid rgba(255, 255, 255, 0.05);
  position: relative;
}

.input-area::before {
  content: '';
  position: absolute;
  top: -1px;
  left: 0;
  right: 0;
  height: 1px;
  background: linear-gradient(90deg, transparent, rgba(0, 255, 157, 0.2), transparent);
}

.input-wrapper {
  position: relative;
  display: flex;
  align-items: flex-end;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.1);
  border-radius: 16px;
  padding: 0.5rem;
  transition: all 0.3s ease;
}

.input-wrapper:focus-within {
  background: rgba(255, 255, 255, 0.05);
  border-color: rgba(0, 255, 157, 0.4);
  box-shadow: 0 0 0 4px rgba(0, 255, 157, 0.05);
}

.input-decorations {
  padding: 0.75rem 0.5rem 0.75rem 1rem;
  color: var(--accent-color);
  opacity: 0.7;
}

.chat-input {
  flex: 1;
  background: transparent;
  border: none;
  color: #fff;
  font-family: inherit;
  font-size: 1rem;
  padding: 0.75rem 0.5rem;
  resize: none;
  outline: none;
  min-height: 24px;
  max-height: 200px;
  line-height: 1.5;
}

.chat-input::placeholder {
  color: rgba(255, 255, 255, 0.3);
}

.send-button {
  background: rgba(255, 255, 255, 0.05);
  border: 1px solid rgba(255, 255, 255, 0.1);
  color: var(--text-secondary);
  width: 44px;
  height: 44px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.2s cubic-bezier(0.175, 0.885, 0.32, 1.275);
  margin-left: 0.5rem;
}

.send-button.active {
  background: var(--accent-color);
  border-color: var(--accent-color);
  color: #000;
  box-shadow: 0 4px 15px rgba(0, 255, 157, 0.3);
}

.send-button.active:hover {
  transform: translateY(-2px) scale(1.05);
  box-shadow: 0 6px 20px rgba(0, 255, 157, 0.4);
}

.send-button:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.spinner {
  animation: spin 1s linear infinite;
}

@keyframes spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

.input-footer {
  display: flex;
  justify-content: space-between;
  padding: 0.75rem 0.5rem 0;
  font-size: 0.7rem;
  color: var(--text-secondary);
  font-family: 'Fira Code', monospace;
  opacity: 0.6;
}

/* Markdown specific overrides for this component */
:deep(.markdown-body p:last-child) {
  margin-bottom: 0;
}

@media (max-width: 768px) {
  .chat-container {
    height: calc(100vh - 100px);
  }
  .messages-area {
    padding: 1rem;
  }
  .message-wrapper {
    max-width: 95%;
  }
  .input-area {
    padding: 1rem;
  }
  .input-footer span:last-child {
    display: none;
  }
}
</style>
