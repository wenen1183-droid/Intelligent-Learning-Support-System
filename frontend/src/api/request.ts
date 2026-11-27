import axios, { type AxiosError, type AxiosRequestConfig, type AxiosResponse } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResponse, Query } from '@/types/api'

const TOKEN_KEY = 'smart_study_token'

export function getStoredToken(): string {
  return localStorage.getItem(TOKEN_KEY) || ''
}

export function saveToken(token: string): void {
  localStorage.setItem(TOKEN_KEY, token)
}

export function removeToken(): void {
  localStorage.removeItem(TOKEN_KEY)
}

export class ApiError extends Error {
  code: number
  requestId?: string
  /** 稳定业务原因码（AI_INPUT_BLOCKED / AI_OUTPUT_INVALID / DATA_EXPORT_BLOCKED / RESOURCE_ACCESS_DENIED） */
  reasonCode?: string
  /** 安全事件编号：异步任务弹窗按此去重 */
  eventId?: number

  constructor(code: number, message: string, requestId?: string, reasonCode?: string, eventId?: number) {
    super(message)
    this.code = code
    this.requestId = requestId
    this.reasonCode = reasonCode
    this.eventId = eventId
  }
}

/** 安全类错误由业务页面弹出对应安全提示，不再触发全局 ElMessage（避免同一错误弹两次） */
const SECURITY_ERROR_CODES = new Set([42211, 42212, 42213, 42215, 40311])

export function isSecurityErrorCode(code?: number): boolean {
  return code != null && SECURITY_ERROR_CODES.has(code)
}

const instance = axios.create({
  baseURL: '/api/v1',
  timeout: 60000
})

let csrfToken = ''
let csrfPending: Promise<string> | null = null

function readCookie(name: string): string {
  const matched = document.cookie.match(new RegExp(`(?:^|; )${name}=([^;]*)`))
  return matched ? decodeURIComponent(matched[1]) : ''
}

/**
 * 获取 CSRF Token：优先使用 Cookie 中的值，否则调用 /auth/csrf 获取。
 * 后端要求所有非安全方法携带 X-CSRF-Token 且与 Cookie 一致。
 */
async function fetchCsrfToken(): Promise<string> {
  if (csrfToken) {
    return csrfToken
  }
  const cookie = readCookie('XSRF-TOKEN')
  if (cookie) {
    csrfToken = cookie
    return csrfToken
  }
  if (!csrfPending) {
    csrfPending = axios
      .get<ApiResponse<{ token: string }>>('/api/v1/auth/csrf')
      .then((response) => {
        csrfToken = response.data.data?.token || ''
        return csrfToken
      })
      .finally(() => {
        csrfPending = null
      })
  }
  return csrfPending
}

instance.interceptors.request.use(async (config) => {
  const token = getStoredToken()
  if (token) {
    config.headers['Authorization'] = `Bearer ${token}`
  }
  const method = (config.method || 'get').toUpperCase()
  const url = config.url || ''
  if (!['GET', 'HEAD', 'OPTIONS'].includes(method) && !url.includes('/auth/login')) {
    const csrf = await fetchCsrfToken()
    if (csrf) {
      config.headers['X-CSRF-Token'] = csrf
    }
  }
  return config
})

instance.interceptors.response.use(
  (response: AxiosResponse): any => {
    if (response.config.responseType === 'blob') {
      return response
    }
    const body = response.data as ApiResponse<unknown>
    if (body && typeof body.code === 'number') {
      if (body.code === 0) {
        return body.data
      }
      if (!isSecurityErrorCode(body.code)) {
        ElMessage.error(body.message || '请求失败')
      }
      return Promise.reject(
        new ApiError(body.code, body.message, body.requestId, body.reasonCode || undefined, body.eventId || undefined)
      )
    }
    return response.data
  },
  (error: AxiosError<ApiResponse<unknown>>) => {
    const status = error.response?.status
    const body = error.response?.data
    let message = body?.message
    if (!message) {
      if (status === 401) message = '登录状态已失效，请重新登录'
      else if (status === 403) message = '无权限访问该资源'
      else if (status === 429) message = '操作过于频繁，请稍后重试'
      else if (status) message = `请求失败（HTTP ${status}）`
      else message = '网络异常，请确认后端服务已启动'
    }
    if (status === 401) {
      removeToken()
      csrfToken = ''
      if (!window.location.pathname.startsWith('/login')) {
        window.location.assign('/login')
      }
    }
    if (body?.code === 40302) {
      // CSRF 失效，下次请求重新获取
      csrfToken = ''
    }
    if (!isSecurityErrorCode(body?.code)) {
      ElMessage.error(message)
    }
    return Promise.reject(
      new ApiError(
        body?.code ?? status ?? 50001,
        message,
        body?.requestId,
        body?.reasonCode || undefined,
        body?.eventId || undefined
      )
    )
  }
)

export const http = {
  get<T>(url: string, params?: Query, config?: AxiosRequestConfig): Promise<T> {
    return instance.get(url, { params, ...config }) as unknown as Promise<T>
  },
  post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
    return instance.post(url, data, config) as unknown as Promise<T>
  },
  put<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
    return instance.put(url, data, config) as unknown as Promise<T>
  },
  delete<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
    return instance.delete(url, config) as unknown as Promise<T>
  },
  upload<T>(url: string, formData: FormData): Promise<T> {
    return instance.post(url, formData, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }) as unknown as Promise<T>
  },
  download(url: string, params?: Query): Promise<AxiosResponse<Blob>> {
    return instance.get(url, { params, responseType: 'blob' }) as unknown as Promise<AxiosResponse<Blob>>
  }
}
