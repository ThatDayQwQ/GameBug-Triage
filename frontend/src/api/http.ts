import axios, { type AxiosRequestConfig } from 'axios'
import type { ApiResponse } from './types'

export type AuthScope = 'player' | 'admin'

export const TOKEN_KEYS: Record<AuthScope, string> = {
  player: 'gbt_user_token',
  admin: 'gbt_admin_token'
}

export const NAME_KEYS: Record<AuthScope, string> = {
  player: 'gbt_user_name',
  admin: 'gbt_admin_name'
}

export class ApiError extends Error {
  code: number

  constructor(code: number, message: string) {
    super(message)
    this.name = 'ApiError'
    this.code = code
  }
}

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError
}

export function getToken(scope: AuthScope): string {
  return localStorage.getItem(TOKEN_KEYS[scope]) || ''
}

export function getName(scope: AuthScope): string {
  return localStorage.getItem(NAME_KEYS[scope]) || ''
}

export function saveAuth(scope: AuthScope, token: string, name: string): void {
  localStorage.setItem(TOKEN_KEYS[scope], token)
  localStorage.setItem(NAME_KEYS[scope], name)
}

export function clearAuth(scope: AuthScope): void {
  localStorage.removeItem(TOKEN_KEYS[scope])
  localStorage.removeItem(NAME_KEYS[scope])
}

/** 根据接口前缀判断本次请求用哪套 token，避免玩家/管理员串用 */
function scopeOf(url?: string): AuthScope | null {
  if (!url) return null
  if (url.startsWith('/user')) return 'player'
  if (
    url.startsWith('/admin') ||
    url.startsWith('/document') ||
    url.startsWith('/chat')
  ) {
    return 'admin'
  }
  return null
}

function redirectToLogin(scope: AuthScope): void {
  const target = scope === 'admin' ? '#/admin/login' : '#/login'
  if (location.hash !== target) location.hash = target
}

export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message
  if (error instanceof Error) return error.message
  return '请求失败，请稍后重试'
}

const instance = axios.create({
  baseURL: import.meta.env.VITE_API_BASE || '',
  timeout: 20000
})

instance.interceptors.request.use((config) => {
  const scope = scopeOf(config.url)
  const token = scope ? getToken(scope) : ''
  if (token) {
    config.headers = config.headers || {}
    config.headers.Authorization = token
  }
  return config
})

instance.interceptors.response.use(
  (response) => {
    const body = response.data as ApiResponse<unknown>
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return body.data as never
      throw new ApiError(body.code, body.message || '请求失败')
    }
    return body as never
  },
  (error) => {
    const scope = scopeOf(error.config?.url)
    if (error.response) {
      const status: number = error.response.status
      const body = error.response.data as ApiResponse<unknown> | undefined
      if (status === 401 && scope) {
        clearAuth(scope)
        redirectToLogin(scope)
        return Promise.reject(new ApiError(401, '登录已过期，请重新登录'))
      }
      return Promise.reject(
        new ApiError(body?.code ?? status, body?.message || `请求失败（HTTP ${status}）`)
      )
    }
    if (error.code === 'ECONNABORTED') {
      return Promise.reject(new ApiError(-1, '请求超时，请稍后重试'))
    }
    return Promise.reject(new ApiError(-1, '网络异常，请确认后端服务已启动'))
  }
)

async function request<T>(config: AxiosRequestConfig): Promise<T> {
  return (await instance.request(config)) as unknown as T
}

export const http = {
  get: <T>(url: string, params?: Record<string, unknown>, config?: AxiosRequestConfig) =>
    request<T>({ ...config, method: 'get', url, params }),
  post: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    request<T>({ ...config, method: 'post', url, data }),
  put: <T>(url: string, data?: unknown, config?: AxiosRequestConfig) =>
    request<T>({ ...config, method: 'put', url, data }),
  delete: <T>(url: string, params?: Record<string, unknown>, config?: AxiosRequestConfig) =>
    request<T>({ ...config, method: 'delete', url, params })
}
