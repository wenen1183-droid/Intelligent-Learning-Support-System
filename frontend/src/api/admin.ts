import { http } from './request'
import type {
  ClassForm,
  ClassItem,
  ClassMember,
  MyClass,
  PageResult,
  Query,
  Role,
  UserCreateForm,
  UserDetail,
  UserItem,
  UserUpdateForm,
  AiAuditLog,
  WebAuditLog,
  TraceResult
} from '@/types/api'

export function pageUsers(params: Query) {
  return http.get<PageResult<UserItem>>('/admin/users', params)
}

export function createUser(data: UserCreateForm) {
  return http.post<{ id: number }>('/admin/users', data)
}

export function getUser(id: number) {
  return http.get<UserDetail>(`/admin/users/${id}`)
}

export function updateUser(id: number, data: UserUpdateForm) {
  return http.put<void>(`/admin/users/${id}`, data)
}

export function deleteUser(id: number) {
  return http.delete<void>(`/admin/users/${id}`)
}

export function resetUserPassword(id: number, newPassword: string) {
  return http.post<void>(`/admin/users/${id}/reset-password`, { newPassword })
}

export function pageClasses(params: Query) {
  return http.get<PageResult<ClassItem>>('/admin/classes', params)
}

export function createClass(data: ClassForm) {
  return http.post<{ id: number }>('/admin/classes', data)
}

export function updateClass(id: number, data: ClassForm) {
  return http.put<void>(`/admin/classes/${id}`, data)
}

export function deleteClass(id: number) {
  return http.delete<void>(`/admin/classes/${id}`)
}

export function classMembers(id: number, memberRole?: Role | string) {
  return http.get<ClassMember[]>(`/admin/classes/${id}/members`, { memberRole })
}

export function addClassMember(id: number, userId: number, memberRole: string) {
  return http.post<void>(`/admin/classes/${id}/members`, { userId, memberRole })
}

export function removeClassMember(id: number, userId: number) {
  return http.delete<void>(`/admin/classes/${id}/members/${userId}`)
}

export function myClasses() {
  return http.get<MyClass[]>('/classes/my')
}

export function pageAiAudit(params: Query) {
  return http.get<PageResult<AiAuditLog>>('/admin/audit/ai', params)
}

export function pageWebAudit(params: Query) {
  return http.get<PageResult<WebAuditLog>>('/admin/audit/web', params)
}

export function traceAudit(requestId: string) {
  return http.get<TraceResult>('/admin/audit/trace', { requestId })
}
