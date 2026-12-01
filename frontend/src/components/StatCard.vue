<template>
  <div class="stat-card" :class="`accent-${accent}`">
    <div class="stat-label">
      {{ label }}
      <span>{{ code }}</span>
    </div>
    <div class="stat-value">
      {{ value ?? '—' }}<em v-if="suffix">{{ suffix }}</em>
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    label: string
    code: string
    value: string | number | null | undefined
    suffix?: string
    accent?: 'brand' | 'lime' | 'orange' | 'red' | 'violet'
  }>(),
  {
    suffix: '',
    accent: 'brand'
  }
)
</script>

<style scoped>
.stat-card {
  position: relative;
  min-height: 96px;
  padding: 18px 20px 16px;
  overflow: hidden;
  border: 1px solid rgba(220, 228, 238, 0.92);
  border-radius: var(--gbt-radius-lg);
  background: rgba(255, 255, 255, 0.88);
  box-shadow: 0 6px 18px rgba(22, 32, 43, 0.04);
}
.stat-card::after {
  content: "";
  position: absolute;
  right: -26px;
  top: -32px;
  width: 104px;
  height: 104px;
  border-radius: 50%;
  background: var(--stat-soft, rgba(14, 124, 134, 0.07));
}
.stat-card.accent-brand {
  --stat-color: var(--gbt-brand);
  --stat-soft: rgba(14, 124, 134, 0.08);
}
.stat-card.accent-lime {
  --stat-color: var(--gbt-lime);
  --stat-soft: rgba(91, 140, 26, 0.08);
}
.stat-card.accent-orange {
  --stat-color: var(--gbt-orange);
  --stat-soft: rgba(217, 119, 6, 0.08);
}
.stat-card.accent-red {
  --stat-color: var(--gbt-red);
  --stat-soft: rgba(217, 74, 90, 0.08);
}
.stat-card.accent-violet {
  --stat-color: var(--gbt-violet);
  --stat-soft: rgba(109, 91, 208, 0.08);
}
.stat-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--gbt-muted);
  font-size: 12px;
}
.stat-label span {
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 8px;
  letter-spacing: 0.12em;
}
.stat-value {
  margin-top: 12px;
  color: var(--stat-color);
  font-family: var(--gbt-font-display);
  font-size: 30px;
  line-height: 1;
  letter-spacing: -0.03em;
}
.stat-value em {
  margin-left: 4px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-body);
  font-size: 11px;
  font-style: normal;
  font-weight: 400;
  letter-spacing: 0;
}
</style>
