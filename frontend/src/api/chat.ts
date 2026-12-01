import { getToken } from './http'

export interface ChatPayload {
  sessionId: string
  question: string
}

export interface ChatEvent {
  type: 'status' | 'token' | 'tool_call' | 'tool_result' | 'done' | 'error'
  content?: string
  name?: string
  args?: string
}

/**
 * AI 助手 SSE：必须用 fetch 读流，原生 EventSource 带不了 Authorization 头。
 * 返回的 async generator 把 SSE 帧解析成 ChatEvent。
 */
export async function* streamChat(
  payload: ChatPayload,
  signal?: AbortSignal
): AsyncGenerator<ChatEvent, void, unknown> {
  const response = await fetch('/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      Authorization: getToken('admin')
    },
    body: JSON.stringify(payload),
    signal
  })

  if (response.status === 401) {
    localStorage.removeItem('gbt_admin_token')
    localStorage.removeItem('gbt_admin_name')
    location.hash = '#/admin/login'
    throw new Error('登录已过期，请重新登录')
  }
  if (!response.ok) {
    const text = await response.text().catch(() => '')
    throw new Error(text || `AI 服务请求失败（HTTP ${response.status}）`)
  }
  if (!response.body) throw new Error('当前浏览器不支持流式响应')

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  const emitFrame = (frame: string): ChatEvent | null => {
    const lines = frame.split(/\r?\n/)
    let eventName = ''
    const dataLines: string[] = []
    for (const line of lines) {
      if (line.startsWith('event:')) eventName = line.slice(6).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).trimStart())
    }
    if (!dataLines.length) return null
    const raw = dataLines.join('\n')
    if (!raw || raw === '[DONE]') return { type: 'done' }
    try {
      const parsed = JSON.parse(raw) as ChatEvent
      if (eventName === 'error' && parsed.type !== 'error') parsed.type = 'error'
      return parsed
    } catch {
      return { type: 'token', content: raw }
    }
  }

  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const frames = buffer.split(/\r?\n\r?\n/)
    buffer = frames.pop() || ''
    for (const frame of frames) {
      const event = emitFrame(frame)
      if (event) yield event
    }
  }
  buffer += decoder.decode()
  if (buffer.trim()) {
    const event = emitFrame(buffer)
    if (event) yield event
  }
}
