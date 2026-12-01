<template>
  <div class="assistant-page">
    <AdminPageHeader title="✦ AI 复审助手" subtitle="基于分类体系与历史工单的智能对话 · 会话独立保存">
      <template #actions>
        <el-tag type="success" effect="light">知识库增强</el-tag>
        <el-tag effect="plain">分类体系 + 历史工单</el-tag>
        <el-button @click="router.push('/admin/tickets')">
          <el-icon><Back /></el-icon>
          返回工作台
        </el-button>
      </template>
    </AdminPageHeader>

    <section class="chat-shell">
      <aside class="chat-sidebar">
        <el-button type="primary" class="new-chat-btn" @click="newSession()">
          <el-icon><Plus /></el-icon>
          新建对话
        </el-button>
        <el-scrollbar class="session-scroll">
          <button
            v-for="session in sessions"
            :key="session.id"
            type="button"
            class="session-item"
            :class="{ active: session.id === activeSessionId }"
            @click="activeSessionId = session.id"
          >
            <el-icon><ChatLineRound /></el-icon>
            <span>{{ session.title }}</span>
            <el-icon class="session-delete" @click.stop="deleteSession(session.id)"><Close /></el-icon>
          </button>
          <div v-if="!sessions.length" class="session-empty">暂无会话</div>
        </el-scrollbar>
        <div class="sidebar-foot">会话保存在本地 · 刷新不丢失</div>
      </aside>

      <section class="chat-main">
        <el-scrollbar ref="scrollRef" class="chat-scroll">
          <div v-if="!currentMessages.length" class="chat-empty">
            <div class="empty-mark">✦</div>
            <h2>有什么可以帮你复审的？</h2>
            <p>分类边界拿不准时，直接问 AI。它会检索分类体系与历史工单来回答。</p>
            <div class="quick-questions">
              <el-button
                v-for="question in quickQuestions"
                :key="question"
                plain
                @click="askQuick(question)"
              >
                {{ question }}
              </el-button>
            </div>
          </div>

          <div v-else class="message-list">
            <div
              v-for="(message, index) in currentMessages"
              :key="index"
              class="chat-message"
              :class="message.role"
            >
              <div class="message-avatar">{{ message.role === 'user' ? '我' : '✦' }}</div>
              <div class="message-bubble">
                <div v-if="message.role === 'assistant' && message.status" class="message-status">
                  <span class="status-dot"></span>{{ message.status }}
                </div>
                <div class="message-content">{{ message.content }}<span v-if="message.streaming" class="stream-cursor">▍</span></div>
              </div>
            </div>
          </div>
        </el-scrollbar>

        <div class="chat-input-wrap">
          <div v-if="contextPending" class="context-chip">
            <el-icon><Paperclip /></el-icon>
            <span>首次提问将附带工单 <b>{{ contextTicketNo }}</b> 的详情，发送后此提示消失</span>
          </div>
          <div class="chat-input-row">
            <el-input
              ref="inputRef"
              v-model="question"
              type="textarea"
              :autosize="{ minRows: 1, maxRows: 5 }"
              resize="none"
              placeholder="输入你的问题，回车发送（Shift+Enter 换行）…"
              @keydown="onKeydown"
            />
            <el-button
              type="primary"
              class="send-btn"
              :loading="sending"
              :disabled="!question.trim()"
              @click="send"
            >
              {{ sending ? '分析中…' : '发送' }}
            </el-button>
          </div>
        </div>
      </section>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Back, ChatLineRound, Close, Paperclip, Plus } from '@element-plus/icons-vue'
import AdminPageHeader from '@/components/AdminPageHeader.vue'
import { streamChat } from '@/api/chat'
import { getTicketDetail } from '@/api/tickets'
import { errorMessage } from '@/api/http'
import { useCatalogStore } from '@/stores/catalog'
import type { TicketDetail } from '@/api/types'

interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
  status?: string
  streaming?: boolean
}

interface ChatSession {
  id: string
  title: string
  messages: ChatMessage[]
}

const STORAGE_KEY = 'gbt_assistant_sessions_v1'
const route = useRoute()
const router = useRouter()
const catalog = useCatalogStore()
const sessions = ref<ChatSession[]>([])
const activeSessionId = ref('')
const question = ref('')
const sending = ref(false)
const scrollRef = ref()
const inputRef = ref()
const contextPending = ref(false)
const contextTicketNo = ref('')
const contextText = ref('')
let abortController: AbortController | null = null

const quickQuestions = [
  'CLIENT_CRASH 和 CLIENT_LAG 怎么区分？',
  '历史上副本黑屏类问题最终怎么分类？',
  '玩家自报分类不可信时怎么判断？'
]

const activeSession = computed(() => sessions.value.find((item) => item.id === activeSessionId.value) || null)
const currentMessages = computed(() => activeSession.value?.messages || [])

function makeId(): string {
  return `sess-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`
}

function createSession(title = '新对话'): ChatSession {
  const session: ChatSession = { id: makeId(), title, messages: [] }
  sessions.value.unshift(session)
  activeSessionId.value = session.id
  return session
}

function newSession(title = '新对话') {
  createSession(title)
  question.value = ''
  saveSessions()
  nextTick(scrollToBottom)
}

function deleteSession(id: string) {
  const index = sessions.value.findIndex((item) => item.id === id)
  if (index >= 0) sessions.value.splice(index, 1)
  if (activeSessionId.value === id) {
    activeSessionId.value = sessions.value[0]?.id || ''
  }
  if (!sessions.value.length) newSession()
  saveSessions()
}

function saveSessions() {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(sessions.value))
}

function loadSessions() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    sessions.value = raw ? (JSON.parse(raw) as ChatSession[]) : []
  } catch {
    sessions.value = []
  }
  if (!sessions.value.length) newSession()
  else activeSessionId.value = sessions.value[0].id
}

function scrollToBottom() {
  const wrap = scrollRef.value?.wrapRef as HTMLElement | undefined
  if (wrap) wrap.scrollTop = wrap.scrollHeight
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey) {
    event.preventDefault()
    send()
  }
}

function askQuick(text: string) {
  question.value = text
  send()
}

async function loadTicketContext() {
  const rawId = route.query.ticketId
  if (typeof rawId !== 'string' || !rawId) return
  contextPending.value = true
  contextTicketNo.value = `#${rawId}`
  try {
    const detail = await getTicketDetail(Number(rawId))
    contextTicketNo.value = detail.ticket.ticketNo
    const playerCategory = catalog.categoryName(detail.ticket.playerCategoryCode)
    const aiCategory = catalog.categoryName(detail.ticket.aiCategoryCode)
    contextText.value = [
      '【当前复审工单】',
      `工单号：${detail.ticket.ticketNo}`,
      `标题：${detail.ticket.title}`,
      `平台：${detail.ticket.platform} ${detail.ticket.appVersion}`,
      `玩家自报：${playerCategory}`,
      `AI 建议：${aiCategory}（${detail.ticket.aiConfidence != null ? Math.round(Number(detail.ticket.aiConfidence) * 100) : '—'}%）`,
      `AI 理由：${detail.ticket.aiReason || '暂无'}`,
      '【我的问题】',
      ''
    ].join('\n')
  } catch {
    contextText.value = `【当前复审工单】\n工单号：${rawId}\n【我的问题】\n`
  }
}

async function send() {
  const raw = question.value.trim()
  if (!raw || sending.value) return
  if (!activeSession.value) newSession()

  const session = activeSession.value
  if (!session) return
  if (session.messages.length === 0) session.title = raw.slice(0, 18)

  const actualQuestion = contextPending.value ? contextText.value + raw : raw
  if (contextPending.value) {
    contextPending.value = false
    router.replace({ query: {} })
  }

  const messages = session.messages
  messages.push({ role: 'user', content: raw })
  messages.push({ role: 'assistant', content: '', status: 'AI 正在分析…', streaming: true })
  const assistant = messages[messages.length - 1]
  question.value = ''
  sending.value = true
  saveSessions()
  await nextTick()
  scrollToBottom()

  abortController = new AbortController()
  try {
    for await (const event of streamChat({ sessionId: session.id, question: actualQuestion }, abortController.signal)) {
      if (event.type === 'status') {
        assistant.status = event.content || 'AI 正在分析…'
      } else if (event.type === 'token') {
        if (assistant.status) assistant.status = ''
        assistant.content += event.content || ''
        await nextTick()
        scrollToBottom()
      } else if (event.type === 'tool_call') {
        assistant.status = event.name === 'search_spec' ? '正在检索分类规范…' : '正在检索历史案例…'
      } else if (event.type === 'error') {
        throw new Error(event.content || 'AI 服务返回错误')
      } else if (event.type === 'done') {
        break
      }
    }
    if (!assistant.content) assistant.content = 'AI 暂未返回内容，请换个问法再试。'
  } catch (error) {
    if ((error as Error).name === 'AbortError') {
      assistant.content += '\n\n（已停止生成）'
    } else {
      assistant.content = assistant.content || `请求失败：${errorMessage(error)}`
      ElMessage.error(errorMessage(error))
    }
  } finally {
    assistant.streaming = false
    assistant.status = ''
    sending.value = false
    abortController = null
    saveSessions()
    await nextTick()
    scrollToBottom()
  }
}

onMounted(async () => {
  loadSessions()
  await catalog.load().catch(() => undefined)
  await loadTicketContext()
  nextTick(scrollToBottom)
})

onBeforeUnmount(() => {
  abortController?.abort()
})
</script>

<style scoped>
.assistant-page {
  display: flex;
  flex-direction: column;
  height: 100vh;
  padding: 0 32px 24px;
}
.chat-shell {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 238px minmax(0, 1fr);
  overflow: hidden;
  border: 1px solid rgba(220, 228, 238, 0.92);
  border-radius: var(--gbt-radius-lg);
  background: rgba(255, 255, 255, 0.84);
  box-shadow: var(--gbt-shadow-sm);
}
.chat-sidebar {
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 18px 12px 12px;
  border-right: 1px solid var(--gbt-line-soft);
  background: #fbfdfe;
}
.new-chat-btn {
  width: 100%;
  margin-bottom: 14px;
}
.session-scroll {
  flex: 1;
  min-height: 0;
}
.session-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 10px 11px;
  margin: 2px 0;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  color: var(--gbt-muted);
  font-size: 11px;
  text-align: left;
  transition: all 0.16s ease;
}
.session-item:hover {
  background: #f3f7fa;
  color: var(--gbt-text);
}
.session-item.active {
  border-color: rgba(14, 124, 134, 0.16);
  background: rgba(14, 124, 134, 0.07);
  color: var(--gbt-brand);
}
.session-item span {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.session-delete {
  flex: none;
  opacity: 0;
  font-size: 11px;
}
.session-item:hover .session-delete {
  opacity: 0.7;
}
.session-empty {
  padding: 18px 8px;
  color: var(--gbt-faint);
  font-size: 10px;
  text-align: center;
}
.sidebar-foot {
  padding-top: 11px;
  border-top: 1px solid var(--gbt-line-soft);
  color: var(--gbt-faint);
  font-size: 9px;
  text-align: center;
}
.chat-main {
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
}
.chat-scroll {
  flex: 1;
  min-height: 0;
}
.chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  padding: 48px 24px;
  text-align: center;
}
.empty-mark {
  width: 54px;
  height: 54px;
  display: grid;
  place-items: center;
  border-radius: 15px;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.08);
  font-size: 25px;
}
.chat-empty h2 {
  margin: 17px 0 7px;
  font-family: var(--gbt-font-display);
  font-size: 23px;
  letter-spacing: -0.02em;
}
.chat-empty p {
  max-width: 400px;
  margin: 0;
  color: var(--gbt-muted);
  font-size: 11.5px;
  line-height: 1.8;
}
.quick-questions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 7px;
  max-width: 560px;
  margin-top: 20px;
}
.quick-questions :deep(.el-button) {
  margin: 0;
  font-size: 10.5px;
}
.message-list {
  max-width: 860px;
  margin: 0 auto;
  padding: 28px 30px 24px;
}
.chat-message {
  display: flex;
  gap: 11px;
  margin-bottom: 20px;
}
.message-avatar {
  width: 30px;
  height: 30px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 9px;
  font-size: 10px;
  font-weight: 600;
}
.chat-message.user .message-avatar {
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
}
.chat-message.assistant .message-avatar {
  color: var(--gbt-lime);
  background: rgba(91, 140, 26, 0.10);
  border: 1px solid rgba(91, 140, 26, 0.2);
}
.message-bubble {
  min-width: 0;
  max-width: 720px;
  padding: 12px 15px;
  border-radius: 11px;
  font-size: 12px;
  line-height: 1.85;
}
.chat-message.user .message-bubble {
  color: #182b38;
  background: #eaf5f7;
}
.chat-message.assistant .message-bubble {
  border: 1px solid var(--gbt-line-soft);
  color: var(--gbt-text);
  background: #fbfcfd;
}
.message-content {
  white-space: pre-wrap;
  word-break: break-word;
}
.message-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 5px;
  color: var(--gbt-faint);
  font-size: 9px;
}
.status-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--gbt-brand);
  animation: statusPulse 1.2s ease-in-out infinite;
}
.stream-cursor {
  color: var(--gbt-brand);
  animation: cursorBlink 0.8s steps(1) infinite;
}
.chat-input-wrap {
  flex: none;
  padding: 14px 24px 20px;
  border-top: 1px solid var(--gbt-line-soft);
  background: #fff;
}
.context-chip {
  display: flex;
  align-items: center;
  gap: 7px;
  width: fit-content;
  max-width: 100%;
  padding: 7px 10px;
  margin-bottom: 9px;
  border: 1px dashed #cbd5e1;
  border-radius: 7px;
  color: var(--gbt-muted);
  background: #f6f8fb;
  font-size: 10px;
}
.context-chip b {
  color: var(--gbt-brand);
  font-family: var(--gbt-font-mono);
  font-weight: 500;
}
.chat-input-row {
  display: flex;
  align-items: flex-end;
  gap: 9px;
}
.chat-input-row :deep(.el-textarea__inner) {
  min-height: 44px !important;
  padding: 11px 13px;
  background: #fff;
  font-size: 12px;
}
.send-btn {
  flex: none;
  min-width: 86px;
  height: 44px;
}
@keyframes statusPulse {
  0%, 100% { opacity: 0.3; }
  50% { opacity: 1; }
}
@keyframes cursorBlink {
  0%, 49% { opacity: 1; }
  50%, 100% { opacity: 0; }
}
@media (max-width: 1000px) {
  .assistant-page {
    padding: 0 20px 18px;
  }
  .chat-shell {
    grid-template-columns: 190px minmax(0, 1fr);
  }
}
@media (max-width: 720px) {
  .assistant-page {
    height: auto;
    min-height: 100vh;
    padding: 0 16px 16px;
  }
  .chat-shell {
    grid-template-columns: 1fr;
    min-height: 620px;
  }
  .chat-sidebar {
    display: none;
  }
  .message-list {
    padding: 20px 16px;
  }
  .chat-input-wrap {
    padding: 12px 16px 16px;
  }
}
</style>
