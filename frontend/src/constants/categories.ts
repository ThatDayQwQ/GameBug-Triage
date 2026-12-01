export interface DomainMeta {
  label: string
  color: string
  soft: string
}

export const DOMAIN_META: Record<string, DomainMeta> = {
  CLIENT: { label: '客户端与性能', color: '#0e7c86', soft: 'rgba(14, 124, 134, .08)' },
  NETWORK: { label: '网络与连接', color: '#6d5bd0', soft: 'rgba(109, 91, 208, .08)' },
  GAMEPLAY: { label: '战斗与玩法', color: '#d97706', soft: 'rgba(217, 119, 6, .08)' },
  QUEST: { label: '任务与活动', color: '#5b8c1a', soft: 'rgba(91, 140, 26, .08)' },
  PAYMENT: { label: '支付与商城', color: '#d94a5a', soft: 'rgba(217, 74, 90, .08)' },
  ACCOUNT: { label: '账号与安全', color: '#7a5cc4', soft: 'rgba(122, 92, 196, .08)' },
  UI: { label: '界面与表现', color: '#0e8fa0', soft: 'rgba(14, 143, 160, .08)' },
  SOCIAL: { label: '社交与运营', color: '#3d7fb8', soft: 'rgba(61, 127, 184, .08)' },
  OTHER: { label: '其他', color: '#8a97a5', soft: 'rgba(138, 151, 165, .08)' }
}

export const DOMAIN_ORDER = [
  'CLIENT',
  'NETWORK',
  'GAMEPLAY',
  'QUEST',
  'PAYMENT',
  'ACCOUNT',
  'UI',
  'SOCIAL',
  'OTHER'
]

export function domainMeta(domain?: string): DomainMeta {
  return DOMAIN_META[domain || 'OTHER'] || DOMAIN_META.OTHER
}

export function priorityLabel(priority?: string | null): string {
  if (priority === 'HIGH') return '高优先级'
  if (priority === 'LOW') return '低优先级'
  return '普通'
}

export function priorityTagType(priority?: string | null): 'danger' | 'warning' | 'success' | 'info' {
  if (priority === 'HIGH') return 'danger'
  if (priority === 'LOW') return 'success'
  return 'warning'
}

export function ticketStatusText(status?: string): string {
  if (status === 'PENDING_REVIEW') return '待审核'
  if (status === 'CONFIRMED') return '已确认'
  if (status === 'PENDING') return '分诊中'
  return status || '—'
}
