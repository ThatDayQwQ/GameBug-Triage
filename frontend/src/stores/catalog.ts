import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { getAdminCategories } from '@/api/categories'
import type { BugCategory } from '@/api/types'

/** 管理端分类字典缓存：多个页面共用，避免每次进入都重复拉 27 条分类 */
export const useCatalogStore = defineStore('catalog', () => {
  const categories = ref<BugCategory[]>([])
  const loading = ref(false)
  const loaded = ref(false)

  async function load(force = false): Promise<BugCategory[]> {
    if (loaded.value && !force) return categories.value
    if (loading.value) return categories.value
    loading.value = true
    try {
      categories.value = await getAdminCategories()
      loaded.value = true
      return categories.value
    } finally {
      loading.value = false
    }
  }

  const activeCategories = computed(() => categories.value.filter((item) => item.active === 1))

  const nameByCode = computed(() => {
    const map = new Map<string, string>()
    for (const item of categories.value) map.set(item.code, item.name)
    return map
  })

  function categoryName(code?: string | null): string {
    if (!code) return '未分类'
    return nameByCode.value.get(code) || code
  }

  return { categories, activeCategories, loading, loaded, nameByCode, load, categoryName }
})
