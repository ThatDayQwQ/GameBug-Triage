import { http } from './http'
import type { BugCategory } from './types'

export function getPlayerCategories(): Promise<BugCategory[]> {
  return http.get<BugCategory[]>('/user/categories')
}

export function getAdminCategories(): Promise<BugCategory[]> {
  return http.get<BugCategory[]>('/admin/categories')
}

export function createCategory(payload: Partial<BugCategory>): Promise<BugCategory> {
  return http.post<BugCategory>('/admin/categories', payload)
}

export function updateCategory(id: number, payload: Partial<BugCategory>): Promise<BugCategory> {
  return http.put<BugCategory>(`/admin/categories/${id}`, payload)
}

export function disableCategory(id: number): Promise<void> {
  return http.delete<void>(`/admin/categories/${id}`)
}
