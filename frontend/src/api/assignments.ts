import { http } from './request'
import type {
  AssignmentDetail,
  AssignmentForm,
  AssignmentItem,
  PageResult,
  Query,
  SubmissionDetail,
  SubmissionItem,
  WrongQuestion
} from '@/types/api'

export interface AnswerPayload {
  questionId: number
  answerType: string
  studentAnswer: string
}

export function pageAssignments(params: Query) {
  return http.get<PageResult<AssignmentItem>>('/assignments', params)
}

export function createAssignment(data: AssignmentForm) {
  return http.post<{ id: number }>('/assignments', data)
}

export function getAssignment(id: number) {
  return http.get<AssignmentDetail>(`/assignments/${id}`)
}

export function updateAssignment(id: number, data: AssignmentForm) {
  return http.put<void>(`/assignments/${id}`, data)
}

export function deleteAssignment(id: number) {
  return http.delete<void>(`/assignments/${id}`)
}

export function publishAssignment(id: number) {
  return http.post<void>(`/assignments/${id}/publish`)
}

export function assignmentSubmissions(id: number, params: Query) {
  return http.get<PageResult<SubmissionItem>>(`/assignments/${id}/submissions`, params)
}

export function createSubmission(id: number, attemptNo?: number) {
  return http.post<{ submissionId: number; attemptNo: number; status: string }>(
    `/assignments/${id}/submissions`,
    { attemptNo }
  )
}

export function getSubmission(id: number) {
  return http.get<SubmissionDetail>(`/submissions/${id}`)
}

export function saveAnswers(id: number, answers: AnswerPayload[]) {
  return http.put<void>(`/submissions/${id}/answers`, { answers })
}

export function submitAnswers(id: number, answers: AnswerPayload[]) {
  return http.post<{ status: string }>(`/submissions/${id}/submit`, { answers })
}

export function regradeSubmission(id: number, questionIds?: number[]) {
  return http.post<{ taskId: number }>(`/submissions/${id}/regrade`, { questionIds })
}

/** 教师人工调整单题得分（V2.11 M4）：调整分覆盖 AI 批改分计入总分 */
export function adjustAnswerScore(submissionId: number, answerId: number, score: number, comment?: string) {
  return http.put<void>(`/submissions/${submissionId}/answers/${answerId}/score`, { score, comment })
}

export function pageWrongQuestions(params: Query) {
  return http.get<PageResult<WrongQuestion>>('/me/wrong-questions', params)
}
