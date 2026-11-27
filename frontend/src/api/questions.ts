import { http } from './request'
import type {
  AiGeneratePreviewPayload,
  AiGeneratePreviewResult,
  AiGenerateSavePayload,
  AiGenerateTaskView,
  ImportItem,
  ImportItemForm,
  ImportTask,
  PageResult,
  Query,
  QuestionDetail,
  QuestionForm,
  QuestionItem,
  VariantResult
} from '@/types/api'

export function pageQuestions(params: Query) {
  return http.get<PageResult<QuestionItem>>('/questions', params)
}

export function createQuestion(data: QuestionForm) {
  return http.post<{ id: number }>('/questions', data)
}

export function getQuestion(id: number) {
  return http.get<QuestionDetail>(`/questions/${id}`)
}

export function updateQuestion(id: number, data: QuestionForm) {
  return http.put<void>(`/questions/${id}`, data)
}

export function deleteQuestion(id: number) {
  return http.delete<void>(`/questions/${id}`)
}

export function generateVariants(
  id: number,
  data: { count: number; knowledgeIds: number[]; difficultyRange?: { min: number; max: number } }
) {
  return http.post<VariantResult>(`/questions/${id}/variants`, data)
}

export function listVariants(id: number) {
  return http.get<QuestionDetail[]>(`/questions/${id}/variants`)
}

export function reviewVariant(id: number, decision: 'APPROVE' | 'REJECT', comment?: string) {
  return http.post<void>(`/questions/${id}/review`, { decision, comment })
}

// ====== V2.11 M4：可视化 AI 出题（预览 → 编辑勾选 → 保存） ======

export function previewAiQuestions(data: AiGeneratePreviewPayload) {
  // 逐题真实调用大模型（推理模型单题可达数十秒），放宽前端超时避免误判网络异常
  return http.post<AiGeneratePreviewResult>('/questions/ai-generate/preview', data, { timeout: 300000 })
}

// ====== AI 出题异步任务（V2.11）：后端逐题真实生成，前端轮询显示真实逐题进度 ======

/** 创建出题任务（立即返回 taskId，后端逐题执行） */
export function createAiGenerateTask(data: AiGeneratePreviewPayload) {
  return http.post<{ taskId: number }>('/questions/ai-generate/tasks', data)
}

/** 查询出题任务进度与逐题结果 */
export function getAiGenerateTask(taskId: number) {
  return http.get<AiGenerateTaskView>(`/questions/ai-generate/tasks/${taskId}`)
}

/** 当前教师最近一次出题任务（关闭面板/刷新页面后恢复进度）；无任务返回 null */
export function latestAiGenerateTask(sourceQuestionId?: number) {
  return http.get<AiGenerateTaskView | null>('/questions/ai-generate/tasks/latest', { sourceQuestionId })
}

/** 失败题目单独重试（仅 FAILED 项，已完成题目不受影响） */
export function retryAiGenerateItem(itemId: number) {
  return http.post<void>(`/questions/ai-generate/tasks/items/${itemId}/retry`)
}

export function saveAiQuestions(data: AiGenerateSavePayload) {
  return http.post<{ ids: number[] }>('/questions/ai-generate/save', data)
}

export function uploadImport(file: File) {
  const formData = new FormData()
  formData.append('file', file)
  return http.upload<ImportTask>('/questions/import', formData)
}

export function importTask(taskId: number) {
  return http.get<ImportTask>(`/questions/import-tasks/${taskId}`)
}

export function importPreview(taskId: number, params: Query) {
  return http.get<PageResult<ImportItem>>(`/questions/import-tasks/${taskId}/preview`, params)
}

export function updateImportItem(taskId: number, itemNo: number, data: ImportItemForm) {
  return http.put<void>(`/questions/import-tasks/${taskId}/items/${itemNo}`, data)
}

export function confirmImport(taskId: number, itemNos: number[]) {
  return http.post<{ createdQuestionIds: number[] }>(
    `/questions/import-tasks/${taskId}/confirm`,
    { itemNos }
  )
}
