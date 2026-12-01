import { http } from './http'
import type { AdminStats, PlayerInfo } from './types'

function formBody(values: Record<string, string>): URLSearchParams {
  return new URLSearchParams(values)
}

/** 玩家登录：后端用 @RequestParam 接参，必须发 form-urlencoded，不能发 JSON */
export function loginPlayer(username: string, password: string): Promise<string> {
  return http.post<string>('/user/login', formBody({ username, password }))
}

export function getPlayerInfo(): Promise<PlayerInfo> {
  return http.get<PlayerInfo>('/user/userinfo')
}

export function logoutPlayer(): Promise<void> {
  return http.post<void>('/user/logout')
}

/** 管理员登录：同上，form 参数 */
export function loginAdmin(username: string, password: string): Promise<string> {
  return http.post<string>('/admin/login', formBody({ username, password }))
}

export function logoutAdmin(): Promise<void> {
  return http.post<void>('/admin/logout')
}

export function getAdminStats(): Promise<AdminStats> {
  return http.get<AdminStats>('/admin/stats')
}
