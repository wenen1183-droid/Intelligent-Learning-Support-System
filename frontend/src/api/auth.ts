import { http } from './request'
import type { LoginResult, MeInfo } from '@/types/api'

export function login(data: { account: string; password: string }) {
  return http.post<LoginResult>('/auth/login', data)
}

export function me() {
  return http.get<MeInfo>('/auth/me')
}

export function logout() {
  return http.post<void>('/auth/logout')
}

export function changePassword(data: { oldPassword: string; newPassword: string }) {
  return http.put<void>('/auth/password', data)
}
