<template>
  <div class="brand" :class="{ small }">
    <div class="brand-mark">{{ mark }}</div>
    <div v-if="!iconOnly" class="brand-text">
      <strong>{{ name }}</strong>
      <span>{{ sub }}</span>
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    mark?: string
    name?: string
    sub?: string
    small?: boolean
    iconOnly?: boolean
  }>(),
  {
    mark: 'GT',
    name: 'GAMEBUG-TRIAGE',
    sub: 'TRIAGE OPERATIONS',
    small: false,
    iconOnly: false
  }
)
</script>

<style scoped>
.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.brand-mark {
  width: 38px;
  height: 38px;
  flex: none;
  display: grid;
  place-items: center;
  border-radius: 11px;
  color: #fff;
  background: linear-gradient(135deg, #0e7c86, #19a0a8);
  box-shadow: 0 8px 22px rgba(14, 124, 134, 0.22);
  font-family: var(--gbt-font-display);
  font-size: 14px;
  font-weight: 700;
  letter-spacing: 0.02em;
}
.brand.small .brand-mark {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  font-size: 12px;
}
.brand-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.1;
}
.brand-text strong {
  font-family: var(--gbt-font-display);
  font-size: 14px;
  letter-spacing: 0.05em;
  white-space: nowrap;
}
.brand-text span {
  margin-top: 4px;
  color: var(--gbt-faint);
  font-family: var(--gbt-font-mono);
  font-size: 8px;
  letter-spacing: 0.18em;
  white-space: nowrap;
}
</style>
