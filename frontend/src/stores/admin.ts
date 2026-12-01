import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getAdminStats } from '@/api/auth'
import type { AdminStats } from '@/api/types'

export const useAdminStore = defineStore('admin', () => {
  const stats = ref<AdminStats | null>(null)
  const loading = ref(false)

  async function loadStats(force = false) {
    if (loading.value) return stats.value
    if (stats.value && !force) return stats.value
    loading.value = true
    try {
      stats.value = await getAdminStats()
      return stats.value
    } finally {
      loading.value = false
    }
  }

  const pendingCount = computed(() => stats.value?.pendingCount ?? 0)

  return { stats, loading, pendingCount, loadStats }
})
