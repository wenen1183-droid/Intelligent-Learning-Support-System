import { http } from './request'
import type {
  AiSecurityCheckItem,
  ChatMessage,
  ChatReply,
  ChatSession,
  LlmModelOption,
  PageResult,
  Query
} from '@/types/api'

export function createSession(data: { title?: string; relatedQuestionId?: number }) {
  return http.post<{ sessionId: number }>('/chat/sessions', data)
}

export function pageSessions(params: Query) {
  return http.get<PageResult<ChatSession>>('/chat/sessions', params)
}

export function sessionDetail(id: number) {
  return http.get<ChatSession>(`/chat/sessions/${id}`)
}

export function sessionMessages(id: number, params: Query) {
  return http.get<PageResult<ChatMessage>>(`/chat/sessions/${id}/messages`, params)
}

/**
 * 发送一轮答疑（V2.11 M6：modelId 可选，为学生端模型选择器所选模型；
 * 不传时后端按 CHAT 场景默认路由）。失败时前端负责恢复输入，不静默回退。
 */
export function sendMessage(id: number, content: string, modelId?: number | null) {
  const payload: { content: string; modelId?: number | null } = { content }
  if (modelId != null) payload.modelId = modelId
  // 推理模型回答可能超过默认 60 秒，放宽至 120 秒（后端 LLM 超时为 90 秒）
  return http.post<ChatReply>(`/chat/sessions/${id}/messages`, payload, { timeout: 120000 })
}

/** 学生端可用的 CHAT 模型列表（后端只返回启用中的 CHAT/GLOBAL 场景模型，无密钥） */
export function listChatModels() {
  return http.get<LlmModelOption[]>('/llm-models/options', { scene: 'CHAT' })
}

export function closeSession(id: number) {
  return http.delete<void>(`/chat/sessions/${id}`)
}

/** 会话安全检查记录（后端真实结果，权限同会话读取） */
export function sessionSecurityChecks(id: number) {
  return http.get<AiSecurityCheckItem[]>(`/chat/sessions/${id}/security-checks`)
}
