import { http } from './request'
import type { KnowledgeDetail, KnowledgeForm, KnowledgeNode, Query } from '@/types/api'

export function knowledgeTree(params: { subject?: string; textbookVersion?: string } = {}) {
  return http.get<KnowledgeNode[]>('/knowledge/tree', params as Query)
}

export function knowledgeDetail(id: number) {
  return http.get<KnowledgeDetail>(`/knowledge/${id}`)
}

export function createKnowledge(data: KnowledgeForm) {
  return http.post<{ id: number }>('/knowledge', data)
}

export function updateKnowledge(id: number, data: KnowledgeForm) {
  return http.put<void>(`/knowledge/${id}`, data)
}

export function deleteKnowledge(id: number) {
  return http.delete<void>(`/knowledge/${id}`)
}

export function updatePrerequisites(id: number, prerequisiteIds: number[]) {
  return http.put<void>(`/knowledge/${id}/prerequisites`, { prerequisiteIds })
}
