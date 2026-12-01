import { createRouter, createWebHashHistory, type RouteRecordRaw } from 'vue-router'
import { getToken } from '@/api/http'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'user-login',
    component: () => import('@/views/auth/UserLoginView.vue'),
    meta: { public: true, title: '玩家登录' }
  },
  {
    path: '/admin/login',
    name: 'admin-login',
    component: () => import('@/views/auth/AdminLoginView.vue'),
    meta: { public: true, title: '管理员登录' }
  },
  {
    path: '/feedback',
    name: 'feedback',
    component: () => import('@/views/player/FeedbackView.vue'),
    meta: { title: '提交 Bug 反馈', scope: 'player' }
  },
  {
    path: '/feedback/success',
    name: 'feedback-success',
    component: () => import('@/views/player/FeedbackSuccessView.vue'),
    meta: { title: '提交成功', scope: 'player' }
  },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    meta: { scope: 'admin' },
    children: [
      { path: '', redirect: '/admin/tickets' },
      {
        path: 'tickets',
        name: 'admin-tickets',
        component: () => import('@/views/admin/TicketsView.vue'),
        meta: { title: '待审工单', scope: 'admin' }
      },
      {
        path: 'confirmed',
        name: 'admin-confirmed',
        component: () => import('@/views/admin/ConfirmedView.vue'),
        meta: { title: '已确认工单', scope: 'admin' }
      },
      {
        path: 'taxonomy',
        name: 'admin-taxonomy',
        component: () => import('@/views/admin/TaxonomyView.vue'),
        meta: { title: '分类体系', scope: 'admin' }
      },
      {
        path: 'documents',
        name: 'admin-documents',
        component: () => import('@/views/admin/DocumentsView.vue'),
        meta: { title: '知识库文档', scope: 'admin' }
      },
      {
        path: 'assistant',
        name: 'admin-assistant',
        component: () => import('@/views/admin/AssistantView.vue'),
        meta: { title: 'AI 复审助手', scope: 'admin' }
      }
    ]
  },
  { path: '/', redirect: '/feedback' },
  { path: '/:pathMatch(.*)*', redirect: '/feedback' }
]

export const router = createRouter({
  history: createWebHashHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 })
})

router.beforeEach((to) => {
  const playerLogged = !!getToken('player')
  const adminLogged = !!getToken('admin')
  const scope = to.meta.scope as 'player' | 'admin' | undefined

  if (to.name === 'user-login' && playerLogged) return { name: 'feedback' }
  if (to.name === 'admin-login' && adminLogged) return { name: 'admin-tickets' }

  if (scope === 'player' && !playerLogged) {
    return { name: 'user-login', query: { redirect: to.fullPath } }
  }
  if (scope === 'admin' && !adminLogged) {
    return { name: 'admin-login', query: { redirect: to.fullPath } }
  }

  document.title = `${(to.meta.title as string) || '工作台'} · GameBug-Triage`
  return true
})
