<template>
  <main class="auth-page">
    <div class="auth-grid" aria-hidden="true"></div>
    <span class="auth-rail auth-rail-left" aria-hidden="true">{{ railLeft }}</span>
    <span class="auth-rail auth-rail-right" aria-hidden="true">{{ railRight }}</span>

    <header class="auth-topbar">
      <BrandMark :mark="brandMark" :name="brandName" :sub="brandSub" />
      <div class="auth-topbar-right">
        <span class="auth-online"><i></i> {{ statusText }}</span>
        <router-link class="auth-link" :to="switchTo">
          {{ switchLabel }} <span aria-hidden="true">→</span>
        </router-link>
      </div>
    </header>

    <section class="auth-stage">
      <div class="auth-orbit" aria-hidden="true">
        <span class="orbit-mark"></span>
        <span class="orbit-mark"></span>
        <span class="orbit-mark"></span>
        <span class="orbit-mark"></span>
      </div>

      <div class="auth-intro">
        <div class="gbt-eyebrow">{{ eyebrow }}</div>
        <slot name="title" />
        <p>{{ description }}</p>
      </div>

      <div class="auth-card-wrap">
        <div class="auth-card">
          <div class="auth-card-meta">
            <span>AUTH NODE</span>
            <span>{{ nodeLabel }}</span>
          </div>
          <slot />
        </div>

        <div class="auth-proof" aria-label="服务数据">
          <div v-for="item in stats" :key="item.label">
            <strong>{{ item.value }}</strong>
            <span>{{ item.label }}</span>
          </div>
        </div>
      </div>
    </section>

    <footer class="auth-footer">
      <span>{{ footerLeft }}</span>
      <span class="auth-footer-code">{{ footerRight }}</span>
    </footer>
  </main>
</template>

<script setup lang="ts">
import BrandMark from './BrandMark.vue'

withDefaults(
  defineProps<{
    brandMark?: string
    brandName?: string
    brandSub?: string
    statusText?: string
    switchLabel: string
    switchTo: string
    eyebrow: string
    description: string
    nodeLabel: string
    railLeft?: string
    railRight?: string
    footerLeft?: string
    footerRight?: string
    stats?: Array<{ value: string | number; label: string }>
  }>(),
  {
    brandMark: 'GT',
    brandName: 'GAMEBUG-TRIAGE',
    brandSub: 'TRIAGE OPERATIONS',
    statusText: 'SYSTEM ONLINE',
    railLeft: '',
    railRight: '',
    footerLeft: 'GAMEBUG-TRIAGE',
    footerRight: 'TERMINAL / V0.4',
    stats: () => []
  }
)
</script>

<style scoped>
.auth-page {
  position: relative;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  padding: 28px clamp(24px, 4vw, 56px) 16px;
  overflow-x: hidden;
  overflow-y: auto;
}
.auth-grid {
  position: fixed;
  inset: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(14, 124, 134, 0.045) 1px, transparent 1px),
    linear-gradient(90deg, rgba(14, 124, 134, 0.045) 1px, transparent 1px);
  background-size: 64px 64px;
  mask-image: radial-gradient(ellipse at 50% 0%, black 0%, transparent 70%);
}
.auth-topbar {
  position: relative;
  z-index: 3;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}
.auth-topbar-right {
  display: flex;
  align-items: center;
  gap: 24px;
}
.auth-online {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  letter-spacing: 0.18em;
}
.auth-online i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--gbt-brand);
  box-shadow: 0 0 0 4px rgba(14, 124, 134, 0.09), 0 0 14px rgba(14, 124, 134, 0.35);
  animation: authPulse 2.6s ease-in-out infinite;
}
.auth-link {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 10px;
  letter-spacing: 0.08em;
  transition: color 0.18s ease;
}
.auth-link span {
  transition: transform 0.18s ease;
}
.auth-link:hover {
  color: var(--gbt-brand);
}
.auth-link:hover span {
  transform: translateX(3px);
}

.auth-stage {
  position: relative;
  z-index: 1;
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: clamp(20px, 3vh, 30px);
  padding: clamp(18px, 2.5vh, 32px) 0 clamp(14px, 2vh, 24px);
}
.auth-orbit {
  position: absolute;
  top: 50%;
  left: 50%;
  width: min(760px, 78vw);
  aspect-ratio: 1;
  transform: translate(-50%, -50%);
  border: 1px solid rgba(14, 124, 134, 0.10);
  border-radius: 50%;
  pointer-events: none;
  z-index: 0;
}
.auth-orbit::before,
.auth-orbit::after {
  content: "";
  position: absolute;
  border-radius: 50%;
}
.auth-orbit::before {
  inset: 7%;
  border: 1px dashed rgba(14, 124, 134, 0.16);
  animation: authOrbit 52s linear infinite;
}
.auth-orbit::after {
  inset: 21%;
  border: 1px solid rgba(14, 124, 134, 0.08);
  box-shadow: 0 0 80px rgba(14, 124, 134, 0.06);
}
.orbit-mark {
  position: absolute;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--gbt-brand);
  box-shadow: 0 0 0 5px rgba(14, 124, 134, 0.06), 0 0 18px rgba(14, 124, 134, 0.28);
}
.orbit-mark:nth-child(1) { top: -3px; left: calc(50% - 3px); }
.orbit-mark:nth-child(2) { right: -3px; top: calc(50% - 3px); }
.orbit-mark:nth-child(3) { bottom: -3px; left: calc(50% - 3px); }
.orbit-mark:nth-child(4) { left: -3px; top: calc(50% - 3px); }

.auth-intro {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 860px;
  text-align: center;
  animation: authRise 0.7s cubic-bezier(0.2, 0.8, 0.2, 1) both;
}
.auth-intro h1 {
  margin: 13px 0 13px;
  color: var(--gbt-ink);
  font-family: var(--gbt-font-display);
  font-size: clamp(34px, 4.2vw, 56px);
  line-height: 1.12;
  letter-spacing: -0.035em;
}
.auth-intro h1 em {
  font-style: normal;
  color: var(--gbt-brand);
}
.auth-intro p {
  max-width: 620px;
  margin: 0 auto;
  color: var(--gbt-muted);
  font-size: 13px;
  line-height: 1.8;
}
.auth-intro :deep(.auth-break) {
  display: none;
}

.auth-card-wrap {
  position: relative;
  z-index: 2;
  width: min(448px, 100%);
  animation: authRise 0.75s 0.08s cubic-bezier(0.2, 0.8, 0.2, 1) both;
}
.auth-card {
  position: relative;
  width: 100%;
  padding: 28px 32px 24px;
  border: 1px solid rgba(220, 228, 238, 0.96);
  border-radius: 22px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(248, 251, 254, 0.95));
  box-shadow: 0 30px 80px rgba(22, 32, 43, 0.12), inset 0 1px 0 rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(18px);
}
.auth-card::before {
  content: "";
  position: absolute;
  top: -1px;
  left: 50%;
  width: 92px;
  height: 2px;
  transform: translateX(-50%);
  background: linear-gradient(90deg, transparent, var(--gbt-brand), transparent);
  opacity: 0.8;
}
.auth-card-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  margin-bottom: 16px;
  border-bottom: 1px solid var(--gbt-line-faint);
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  letter-spacing: 0.16em;
}
.auth-card-meta span:last-child {
  color: var(--gbt-brand);
}
.auth-card :deep(h2) {
  margin: 0 0 8px;
  font-family: var(--gbt-font-display);
  font-size: 28px;
  line-height: 1.2;
  letter-spacing: -0.01em;
}
.auth-card :deep(.sub) {
  margin: 0 0 18px;
  color: var(--gbt-muted);
  font-size: 12.5px;
  line-height: 1.7;
}
.auth-card :deep(.el-form-item) {
  margin-bottom: 14px;
}
.auth-card :deep(.el-form-item__label) {
  padding-bottom: 7px;
  line-height: 1.2;
}
.auth-card :deep(.el-input__wrapper) {
  min-height: 46px;
  background: #f8fafc;
  border: 1px solid #e3e9f1;
  box-shadow: none;
}
.auth-card :deep(.el-input__wrapper:hover) {
  border-color: #cfdbe6;
  box-shadow: none;
}
.auth-card :deep(.el-input__wrapper.is-focus) {
  border-color: rgba(14, 124, 134, 0.5);
  box-shadow: 0 0 0 3px rgba(14, 124, 134, 0.08);
}
.auth-card :deep(.el-form-item__error) {
  padding-top: 5px;
}
.auth-card :deep(.auth-submit) {
  width: 100%;
  height: 47px;
  margin-top: 2px;
  border-radius: 9px;
}
.auth-card :deep(.auth-submit) .el-icon {
  margin-left: 7px;
  transition: transform 0.18s ease;
}
.auth-card :deep(.auth-submit):hover .el-icon {
  transform: translateX(3px);
}

.auth-proof {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}
.auth-proof div {
  min-width: 106px;
  padding: 0 14px;
  text-align: center;
  border-left: 1px solid #e2e9f1;
}
.auth-proof div:first-child {
  border-left: 0;
}
.auth-proof strong {
  display: block;
  color: var(--gbt-ink);
  font-family: var(--gbt-font-mono);
  font-size: 15px;
  font-weight: 500;
}
.auth-proof span {
  display: block;
  margin-top: 4px;
  color: var(--gbt-muted);
  font-size: 9px;
  letter-spacing: 0.08em;
}

.auth-footer {
  position: relative;
  z-index: 2;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 9px;
  letter-spacing: 0.08em;
}
.auth-footer-code {
  color: #a8b5c3;
}
.auth-rail {
  position: fixed;
  top: 50%;
  z-index: 0;
  writing-mode: vertical-rl;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 8px;
  letter-spacing: 0.3em;
  opacity: 0.55;
  pointer-events: none;
}
.auth-rail-left {
  left: 18px;
  transform: translateY(-50%) rotate(180deg);
}
.auth-rail-right {
  right: 18px;
  transform: translateY(-50%);
}

.auth-card :deep(.demo-account) {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 9px;
  margin-top: 16px;
  padding: 9px 11px;
  border: 1px dashed rgba(14, 124, 134, 0.22);
  border-radius: 8px;
  background: rgba(14, 124, 134, 0.045);
  color: var(--gbt-muted);
  font-family: var(--gbt-font-mono);
  font-size: 10.5px;
  text-align: left;
  transition: border-color 0.18s ease, background 0.18s ease;
}
.auth-card :deep(.demo-account):hover {
  border-color: rgba(14, 124, 134, 0.4);
  background: rgba(14, 124, 134, 0.075);
}
.auth-card :deep(.demo-badge) {
  flex: none;
  padding: 3px 6px;
  border-radius: 4px;
  background: rgba(14, 124, 134, 0.10);
  color: var(--gbt-brand);
  font-size: 8px;
  line-height: 1;
  letter-spacing: 0.14em;
}
.auth-card :deep(.demo-creds) {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.auth-card :deep(.demo-fill) {
  flex: none;
  color: var(--gbt-brand);
  font-size: 9.5px;
}
.auth-card :deep(.auth-note) {
  margin-top: 18px;
  padding-top: 16px;
  border-top: 1px solid var(--gbt-line-faint);
  display: flex;
  align-items: flex-start;
  gap: 8px;
  color: var(--gbt-muted);
  font-size: 10.5px;
  line-height: 1.7;
}
.auth-card :deep(.auth-note) .diamond {
  color: var(--gbt-brand);
}

@keyframes authOrbit {
  to { transform: rotate(360deg); }
}
@keyframes authPulse {
  0%, 100% { opacity: 0.55; }
  50% { opacity: 1; }
}
@keyframes authRise {
  from { opacity: 0; transform: translateY(14px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (max-width: 1280px) {
  .auth-rail {
    display: none;
  }
}
@media (max-height: 820px) and (min-width: 721px) {
  .auth-page {
    padding-top: 20px;
    padding-bottom: 16px;
  }
  .auth-stage {
    gap: 16px;
    padding: 16px 0 14px;
  }
  .auth-intro h1 {
    margin: 10px 0 8px;
    font-size: clamp(30px, 3.5vw, 42px);
  }
  .auth-intro p {
    display: none;
  }
  .auth-card {
    padding: 24px 30px 22px;
  }
  .auth-card-meta {
    padding-bottom: 10px;
    margin-bottom: 14px;
  }
  .auth-card :deep(h2) {
    font-size: 26px;
  }
  .auth-card :deep(.sub) {
    margin-bottom: 18px;
  }
  .auth-card :deep(.el-form-item) {
    margin-bottom: 14px;
  }
  .auth-proof {
    margin-top: 14px;
  }
}
@media (max-width: 720px) {
  .auth-page {
    padding: 20px 18px 16px;
  }
  .auth-topbar-right {
    gap: 12px;
  }
  .auth-online {
    display: none;
  }
  .auth-stage {
    gap: 20px;
    padding: 26px 0 18px;
  }
  .auth-intro :deep(.auth-break) {
    display: block;
  }
  .auth-intro h1 {
    margin: 12px 0 10px;
    font-size: 32px;
  }
  .auth-intro p {
    font-size: 12.5px;
    line-height: 1.7;
  }
  .auth-card {
    padding: 24px 22px 22px;
    border-radius: 18px;
  }
  .auth-card :deep(h2) {
    font-size: 24px;
  }
  .auth-card :deep(.sub) {
    margin-bottom: 18px;
  }
  .auth-proof div {
    min-width: 0;
    padding: 0 10px;
  }
  .auth-proof strong {
    font-size: 13px;
  }
  .auth-proof span {
    font-size: 8px;
  }
  .auth-footer {
    flex-direction: column;
    gap: 6px;
    text-align: center;
    font-size: 8px;
  }
}
</style>
