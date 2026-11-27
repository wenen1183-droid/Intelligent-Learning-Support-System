import { http } from './request'
import type { ClassReport, Query, StudentReport, WeakPoint } from '@/types/api'

export interface ReportQuery {
  subject?: string
  startDate?: string
  endDate?: string
}

export function myReport(params: ReportQuery) {
  return http.get<StudentReport>('/analytics/me', params as Query)
}

export function studentReport(studentId: number, params: ReportQuery) {
  return http.get<StudentReport>(`/analytics/students/${studentId}`, params as Query)
}

export function classReport(classId: number, params: ReportQuery) {
  return http.get<ClassReport>(`/analytics/classes/${classId}`, params as Query)
}

export function classWeakPoints(classId: number, params: ReportQuery) {
  return http.get<WeakPoint[]>(`/analytics/classes/${classId}/weak-points`, params as Query)
}

export function exportClassReport(classId: number, params: ReportQuery) {
  return http.download('/analytics/export', { classId, ...params })
}
