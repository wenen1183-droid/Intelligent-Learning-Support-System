import { http } from './request'
import type { LlmModelForm, LlmModelItem, LlmModelOption, LlmModelTestResult } from '@/types/api'

// ====== 大模型配置接口（V2.11 M2，对接后端 M1 已实现的端点） ======

/** 管理员：模型列表 */
export function listLlmModels() {
  return http.get<LlmModelItem[]>('/admin/llm-models')
}

/** 管理员：新增模型，返回新 id */
export function createLlmModel(data: LlmModelForm) {
  return http.post<{ id: number }>('/admin/llm-models', data)
}

/** 管理员：编辑模型（apiKey 留空 = 保留原值） */
export function updateLlmModel(id: number, data: LlmModelForm) {
  return http.put<void>(`/admin/llm-models/${id}`, data)
}

/** 管理员：删除模型 */
export function deleteLlmModel(id: number) {
  return http.delete<void>(`/admin/llm-models/${id}`)
}

/** 管理员：启用/停用 */
export function setLlmModelEnabled(id: number, enabled: boolean) {
  return http.put<void>(`/admin/llm-models/${id}/enabled`, { enabled })
}

/** 管理员：设为默认模型 */
export function setLlmModelDefault(id: number) {
  return http.put<void>(`/admin/llm-models/${id}/default`)
}

/** 管理员：连接测试（后端真实发起请求，失败如实返回） */
export function testLlmModel(id: number) {
  return http.post<LlmModelTestResult>(`/admin/llm-models/${id}/test`)
}

/** 登录用户：指定场景下可用的模型选项（仅启用，无密钥） */
export function llmModelOptions(scene: string) {
  return http.get<LlmModelOption[]>('/llm-models/options', { scene })
}
