export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  records: T[]
  total: number
  current: number
  size: number
  pages: number
}

export interface PlayerInfo {
  id: number
  username: string
  nickname: string
  userPic?: string | null
  createTime?: string
  updateTime?: string
}

export interface BugCategory {
  id: number
  domain: string
  code: string
  name: string
  definition: string
  keywords: string
  positiveExamples: string
  negativeExamples: string
  sortOrder: number
  active: number
  createTime?: string
  updateTime?: string
}

export interface BugTicket {
  id: number
  ticketNo: string
  userId: number
  title: string
  content: string
  platform: string
  appVersion: string
  playerCategoryCode: string
  attachmentsJson?: string
  aiCategoryCode?: string | null
  aiCategoryName?: string | null
  aiConfidence?: number | null
  taxonomyVersion?: number | null
  aiReason?: string | null
  candidatesJson?: string | null
  evidenceJson?: string | null
  degraded?: number | null
  status: string
  reviewPriority: string
  finalCategoryCode?: string | null
  confirmedBy?: number | null
  confirmedAt?: string | null
  adminNote?: string | null
  createTime: string
  updateTime: string
  /** 后端 XML 联查带出的玩家昵称 */
  playerName?: string | null
  /** 后端 XML 联查带出的确认人昵称 */
  confirmedByName?: string | null
}

export interface TicketAttachment {
  name: string
  url: string
  type: 'image' | 'video' | string
}

export interface TicketCandidate {
  code: string
  score: number
}

export interface TicketEvidence {
  caseId: string
  snippet: string
  similarity: number
}

export interface TicketDetail {
  ticket: BugTicket
  attachments: TicketAttachment[]
  candidates: TicketCandidate[]
  evidence: TicketEvidence[]
}

export interface AdminStats {
  pendingCount: number
  todayCount: number
  adoptRate: number
  avgConfirmSeconds: number | null
}

export type DocumentStatus = 0 | 1 | 2

export interface KnowledgeDocument {
  id: number
  title: string
  fileName: string
  fileUrl: string
  fileType: string
  fileSize: number
  status: DocumentStatus
  collectionName: string
  chunkCount?: number | null
  createTime: string
  updateTime: string
}

export interface TicketQuery {
  status?: string
  priority?: string
  keyword?: string
  mismatch?: boolean
  adopted?: boolean
  corrected?: boolean
  page?: number
  size?: number
}
