import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  TOKEN_KEYS,
  clearAuth,
  getToken,
  getName,
  saveAuth,
  type AuthScope
} from '@/api/http'

export const useAuthStore = defineStore('auth', () => {
  const playerToken = ref(getToken('player'))
  const adminToken = ref(getToken('admin'))
  const playerName = ref(getName('player'))
  const adminName = ref(getName('admin'))

  const isPlayerLoggedIn = computed(() => !!playerToken.value)
  const isAdminLoggedIn = computed(() => !!adminToken.value)

  function setLogin(scope: AuthScope, token: string, name: string) {
    saveAuth(scope, token, name)
    if (scope === 'player') {
      playerToken.value = token
      playerName.value = name
    } else {
      adminToken.value = token
      adminName.value = name
    }
  }

  function logout(scope: AuthScope) {
    clearAuth(scope)
    if (scope === 'player') {
      playerToken.value = ''
      playerName.value = ''
    } else {
      adminToken.value = ''
      adminName.value = ''
    }
  }

  /** 兼容多标签页/请求层直接清理 localStorage 后的状态同步 */
  function syncFromStorage() {
    playerToken.value = localStorage.getItem(TOKEN_KEYS.player) || ''
    adminToken.value = localStorage.getItem(TOKEN_KEYS.admin) || ''
    playerName.value = localStorage.getItem('gbt_user_name') || ''
    adminName.value = localStorage.getItem('gbt_admin_name') || ''
  }

  return {
    playerToken,
    adminToken,
    playerName,
    adminName,
    isPlayerLoggedIn,
    isAdminLoggedIn,
    setLogin,
    logout,
    syncFromStorage
  }
})
