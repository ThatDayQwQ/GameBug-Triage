import { http } from './http'
import type { KnowledgeDocument } from './types'

export function uploadDocument(file: File): Promise<KnowledgeDocument> {
  const data = new FormData()
  data.append('file', file)
  // 同步等 OSS + Python 解析入库，必须给足超时
  return http.post<KnowledgeDocument>('/document/upload', data, { timeout: 180000 })
}

export function listDocuments(status?: number): Promise<KnowledgeDocument[]> {
  return http.get<KnowledgeDocument[]>('/document/list', status === undefined ? undefined : { status })
}

export function getDocument(id: number): Promise<KnowledgeDocument> {
  return http.get<KnowledgeDocument>(`/document/${id}`)
}
