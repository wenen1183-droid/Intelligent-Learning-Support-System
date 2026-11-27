import { http } from './request'
import type {
  PageResult,
  PaperDetail,
  PaperForm,
  PaperItem,
  PaperPreview,
  Query
} from '@/types/api'

export function pagePapers(params: Query) {
  return http.get<PageResult<PaperItem>>('/papers', params)
}

export function createPaper(data: PaperForm) {
  return http.post<{ id: number }>('/papers', data)
}

export function getPaper(id: number) {
  return http.get<PaperDetail>(`/papers/${id}`)
}

export function updatePaper(id: number, data: PaperForm) {
  return http.put<void>(`/papers/${id}`, data)
}

export function deletePaper(id: number) {
  return http.delete<void>(`/papers/${id}`)
}

export function setPaperQuestions(id: number, items: { questionId: number; seq: number; score: number }[]) {
  return http.put<void>(`/papers/${id}/questions`, { items })
}

export function previewPaper(id: number) {
  return http.get<PaperPreview>(`/papers/${id}/preview`)
}
