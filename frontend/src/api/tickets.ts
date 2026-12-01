import { http } from './http'
import type { PageResult, TicketDetail, TicketQuery, BugTicket } from './types'

export function getTickets(query: TicketQuery): Promise<PageResult<BugTicket>> {
  return http.get<PageResult<BugTicket>>('/admin/tickets', { ...query })
}

export function getTicketDetail(id: number): Promise<TicketDetail> {
  return http.get<TicketDetail>(`/admin/tickets/${id}`)
}

export function confirmTicket(
  id: number,
  categoryCode: string,
  note?: string
): Promise<void> {
  return http.post<void>(`/admin/tickets/${id}/confirm`, { categoryCode, note })
}
