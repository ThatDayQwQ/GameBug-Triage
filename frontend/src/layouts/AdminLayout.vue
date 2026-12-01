<template>
  <el-container class="admin-shell">
    <el-aside width="224px" class="sidebar">
      <div class="sidebar-brand">
        <BrandMark mark="GT" name="TRIAGE OPS" sub="GAMEBUG MIDDLEWARE" small />
      </div>

      <el-menu
        :default-active="activeMenu"
        class="side-menu"
        router
      >
        <el-menu-item index="/admin/tickets">
          <el-icon><Tickets /></el-icon>
          <span>待审工单</span>
          <span v-if="adminStore.pendingCount" class="menu-badge">{{ adminStore.pendingCount }}</span>
        </el-menu-item>
        <el-menu-item index="/admin/confirmed">
          <el-icon><CircleCheck /></el-icon>
          <span>已确认</span>
        </el-menu-item>
        <el-menu-item index="/admin/taxonomy">
          <el-icon><Grid /></el-icon>
          <span>分类体系</span>
        </el-menu-item>
        <el-menu-item index="/admin/documents">
          <el-icon><Document /></el-icon>
          <span>知识库文档</span>
        </el-menu-item>
        <el-menu-item index="/admin/assistant">
          <el-icon><ChatDotRound /></el-icon>
          <span>AI 复审助手</span>
        </el-menu-item>
      </el-menu>

      <div class="sidebar-foot">
        <div class="sidebar-user">
          <div class="avatar">{{ avatarText }}</div>
          <div class="user-meta">
            <strong>{{ authStore.adminName || 'admin' }}</strong>
            <span>运营管理员</span>
          </div>
          <el-button text class="logout-btn" @click="onLogout">退出</el-button>
        </div>
        <div class="sidebar-version">TRIAGE OPS / V0.4</div>
      </div>
    </el-aside>

    <el-main class="admin-main">
      <router-view v-slot="{ Component }">
        <transition name="admin-fade" mode="out-in">
          <component :is="Component" />
        </transition>
      </router-view>
    </el-main>
  </el-container>
</template>

<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ChatDotRound, CircleCheck, Document, Grid, Tickets } from '@element-plus/icons-vue'
import BrandMark from '@/components/BrandMark.vue'
import { useAuthStore } from '@/stores/auth'
import { useAdminStore } from '@/stores/admin'
import { logoutAdmin } from '@/api/auth'
import { errorMessage } from '@/api/http'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const adminStore = useAdminStore()

const activeMenu = computed(() => {
  const path = route.path
  if (path.startsWith('/admin/tickets')) return '/admin/tickets'
  if (path.startsWith('/admin/confirmed')) return '/admin/confirmed'
  if (path.startsWith('/admin/taxonomy')) return '/admin/taxonomy'
  if (path.startsWith('/admin/documents')) return '/admin/documents'
  if (path.startsWith('/admin/assistant')) return '/admin/assistant'
  return path
})

const avatarText = computed(() => {
  const name = authStore.adminName || 'A'
  return name.slice(0, 2).toUpperCase()
})

onMounted(() => {
  adminStore.loadStats().catch(() => undefined)
})

async function onLogout() {
  try {
    await ElMessageBox.confirm('退出后需要重新登录，确定退出吗？', '退出登录', {
      confirmButtonText: '退出',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  try {
    await logoutAdmin()
  } catch (error) {
    // 即使服务端 token 已失效，本地也继续登出
    if (!errorMessage(error).includes('登录已过期')) ElMessage.warning(errorMessage(error))
  } finally {
    authStore.logout('admin')
    await router.replace('/admin/login')
  }
}
</script>

<style scoped>
.admin-shell {
  height: 100vh;
  overflow: hidden;
  background: transparent;
}
.sidebar {
  display: flex;
  flex-direction: column;
  border-right: 1px solid rgba(220, 228, 238, 0.9);
  background: rgba(255, 255, 255, 0.78);
  backdrop-filter: blur(18px);
}
.sidebar-brand {
  padding: 25px 20px 22px;
  border-bottom: 1px solid var(--gbt-line-soft);
}
.side-menu {
  flex: 1;
  padding: 14px 10px;
  overflow-y: auto;
  border-right: none;
  background: transparent;
}
.side-menu :deep(.el-menu-item) {
  height: 44px;
  margin: 3px 0;
  padding: 0 12px !important;
  border-radius: 9px;
  color: var(--gbt-muted);
  font-size: 12.5px;
}
.side-menu :deep(.el-menu-item .el-icon) {
  margin-right: 10px;
  font-size: 15px;
}
.side-menu :deep(.el-menu-item:hover) {
  color: var(--gbt-ink);
  background: #f4f8fb;
}
.side-menu :deep(.el-menu-item.is-active) {
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.08);
  font-weight: 600;
}
.side-menu :deep(.el-menu-item.is-active::before) {
  content: "";
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--gbt-brand);
}
.menu-badge {
  margin-left: auto;
  padding: 2px 6px;
  border-radius: 999px;
  color: #fff;
  background: var(--gbt-red);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  line-height: 1.2;
}
.sidebar-foot {
  flex: none;
  padding: 14px 16px 16px;
  border-top: 1px solid var(--gbt-line-soft);
}
.sidebar-user {
  display: flex;
  align-items: center;
  gap: 9px;
}
.avatar {
  width: 32px;
  height: 32px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: var(--gbt-brand);
  background: rgba(14, 124, 134, 0.10);
  font-size: 10px;
  font-weight: 600;
}
.user-meta {
  min-width: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  line-height: 1.2;
}
.user-meta strong {
  overflow: hidden;
  color: var(--gbt-text);
  font-size: 11.5px;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.user-meta span {
  margin-top: 3px;
  color: var(--gbt-faint);
  font-size: 9px;
}
.logout-btn {
  flex: none;
  padding: 4px;
  color: var(--gbt-muted);
  font-size: 10px;
}
.sidebar-version {
  margin-top: 14px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 8px;
  letter-spacing: 0.12em;
}
.admin-main {
  min-width: 0;
  padding: 0;
  overflow-y: auto;
  background: transparent;
}
.admin-fade-enter-active,
.admin-fade-leave-active {
  transition: opacity 0.16s ease;
}
.admin-fade-enter-from,
.admin-fade-leave-to {
  opacity: 0;
}
@media (max-width: 900px) {
  .sidebar {
    width: 72px !important;
  }
  .sidebar-brand {
    padding: 20px 0;
    display: flex;
    justify-content: center;
  }
  .sidebar-brand :deep(.brand-text) {
    display: none;
  }
  .side-menu :deep(.el-menu-item) {
    justify-content: center;
    padding: 0 !important;
  }
  .side-menu :deep(.el-menu-item span:not(.menu-badge)) {
    display: none;
  }
  .side-menu :deep(.el-menu-item .el-icon) {
    margin-right: 0;
  }
  .menu-badge,
  .user-meta,
  .logout-btn,
  .sidebar-version {
    display: none;
  }
  .sidebar-foot {
    padding: 12px;
    display: flex;
    justify-content: center;
  }
}
</style>
