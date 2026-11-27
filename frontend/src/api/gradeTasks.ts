import { http } from './request'
import type { GradeTaskCreatePayload, GradeTaskView } from '@/types/api'

/** 创建批改任务（单份或多份提交；进行中任务不会重复创建） */
export function createGradeTask(data: GradeTaskCreatePayload) {
  return http.post<{ taskIds: number[]; skipped: { submissionId: number; reason: string }[] }>(
    '/teacher/grade-tasks',
    data
  )
}

/** 任务进度/结果查询 */
export function getGradeTask(id: number) {
  return http.get<GradeTaskView>(`/teacher/grade-tasks/${id}`)
}

/** 按提交查询最新任务（面板重新打开后恢复进度） */
export function latestGradeTasks(submissionIds: number[]) {
  return http.get<GradeTaskView[]>('/teacher/grade-tasks/latest', {
    submissionIds: submissionIds.join(',')
  })
}

/** 失败题目单独重试 */
export function retryGradeTaskItem(itemId: number) {
  return http.post<void>(`/teacher/grade-tasks/items/${itemId}/retry`)
}

/** 教师确认采用批改结果（人工调整过的成绩不会被覆盖） */
export function applyGradeTask(id: number, questionIds?: number[]) {
  return http.post<{
    appliedQuestionIds: number[]
    skippedProtected: number[]
    skippedOther: { questionId: number; reason: string }[]
  }>(`/teacher/grade-tasks/${id}/apply`, { questionIds: questionIds ?? null })
}
