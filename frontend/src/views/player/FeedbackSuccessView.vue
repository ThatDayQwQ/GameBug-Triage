<template>
  <main class="success-page">
    <div class="success-grid" aria-hidden="true"></div>
    <div class="success-orbit" aria-hidden="true"></div>

    <section class="success-card gbt-rise">
      <div class="success-icon">
        <el-icon><Check /></el-icon>
      </div>
      <div class="gbt-eyebrow">FEEDBACK RECEIVED</div>
      <h1>反馈已提交</h1>
      <p class="success-desc">
        我们已经收到你的 Bug 反馈。系统正在为你匹配相似问题，运营会在 24 小时内确认分类并跟进处理。
      </p>

      <div class="ticket-box">
        <span>你的工单号</span>
        <div class="ticket-row">
          <strong>{{ ticketNo }}</strong>
          <el-button size="small" @click="copyTicket">
            <el-icon><CopyDocument /></el-icon>
            复制
          </el-button>
        </div>
      </div>

      <div class="success-actions">
        <el-button size="large" @click="router.push('/feedback')">再提交一条</el-button>
        <el-button size="large" type="primary" @click="backToLogin">返回登录</el-button>
      </div>

      <div class="success-meta">
        <span>◇ 后续进度可在游戏内客服记录查看</span>
        <span>◇ 请勿重复提交同一问题</span>
      </div>
    </section>
  </main>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, CopyDocument } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const ticketNo = computed(() => {
  const fromQuery = route.query.ticketNo
  if (typeof fromQuery === 'string' && fromQuery) return fromQuery
  return sessionStorage.getItem('gbt_last_ticket') || '—'
})

async function copyTicket() {
  try {
    await navigator.clipboard.writeText(ticketNo.value)
    ElMessage.success('工单号已复制')
  } catch {
    ElMessage.info(ticketNo.value)
  }
}

async function backToLogin() {
  authStore.logout('player')
  await router.replace('/login')
}
</script>

<style scoped>
.success-page {
  position: relative;
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 30px 20px;
  overflow: hidden;
}
.success-grid {
  position: fixed;
  inset: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(14, 124, 134, 0.04) 1px, transparent 1px),
    linear-gradient(90deg, rgba(14, 124, 134, 0.04) 1px, transparent 1px);
  background-size: 64px 64px;
  mask-image: radial-gradient(ellipse at 50% 0%, black 0%, transparent 72%);
}
.success-orbit {
  position: fixed;
  width: min(720px, 80vw);
  aspect-ratio: 1;
  border: 1px solid rgba(14, 124, 134, 0.1);
  border-radius: 50%;
}
.success-orbit::before {
  content: "";
  position: absolute;
  inset: 10%;
  border: 1px dashed rgba(14, 124, 134, 0.15);
  border-radius: 50%;
}
.success-card {
  position: relative;
  z-index: 1;
  width: min(520px, 100%);
  padding: 40px 42px 32px;
  border: 1px solid rgba(220, 228, 238, 0.96);
  border-radius: 22px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(248, 251, 254, 0.95));
  box-shadow: var(--gbt-shadow-lg);
  text-align: center;
}
.success-icon {
  width: 58px;
  height: 58px;
  margin: 0 auto 18px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #5b8c1a, #86b83f);
  box-shadow: 0 12px 30px rgba(91, 140, 26, 0.25);
  font-size: 27px;
}
.success-card h1 {
  margin: 9px 0 10px;
  font-family: var(--gbt-font-display);
  font-size: 32px;
  letter-spacing: -0.02em;
}
.success-desc {
  margin: 0 auto;
  max-width: 390px;
  color: var(--gbt-muted);
  font-size: 12.5px;
  line-height: 1.8;
}
.ticket-box {
  margin-top: 26px;
  padding: 16px 18px;
  border: 1px solid rgba(14, 124, 134, 0.16);
  border-radius: 12px;
  background: rgba(14, 124, 134, 0.045);
  text-align: left;
}
.ticket-box > span {
  color: var(--gbt-faint);
  font-size: 10px;
}
.ticket-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 5px;
}
.ticket-row strong {
  color: var(--gbt-brand);
  font-family: var(--gbt-font-mono);
  font-size: 18px;
  letter-spacing: 0.02em;
}
.success-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin-top: 24px;
}
.success-meta {
  display: flex;
  flex-direction: column;
  gap: 5px;
  margin-top: 24px;
  padding-top: 17px;
  border-top: 1px solid var(--gbt-line-soft);
  color: var(--gbt-faint);
  font-size: 9.5px;
  text-align: left;
}
@media (max-width: 520px) {
  .success-card {
    padding: 32px 22px 26px;
  }
  .success-card h1 {
    font-size: 28px;
  }
  .ticket-row strong {
    font-size: 15px;
  }
}
</style>
