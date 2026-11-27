import { defineStore } from 'pinia'
import * as authApi from '@/api/auth'
import { getStoredToken, removeToken, saveToken } from '@/api/request'
import type { MeInfo } from '@/types/api'

/**
 * 登录态：token 持久化在 localStorage，用户信息启动时通过 /auth/me 恢复。
 */
export const useAuthStore = defineStore('auth', {
  state: () => ({
    token: getStoredToken(),
    user: null as MeInfo | null,
    ready: false
  }),
  getters: {
    isLoggedIn: (state) => Boolean(state.token && state.user),
    role: (state) => state.user?.role || '',
    classIds: (state) => state.user?.classIds || []
  },
  actions: {
    async login(account: string, password: string) {
      const result = await authApi.login({ account, password })
      saveToken(result.token)
      this.token = result.token
      this.user = {
        id: result.user.id,
        account: result.user.account,
        realName: result.user.realName,
        role: result.user.role,
        classIds: []
      }
      await this.loadMe()
    },
    async loadMe() {
      this.user = await authApi.me()
    },
    async restore() {
      if (!this.token) {
        this.ready = true
        return
      }
      try {
        await this.loadMe()
      } catch {
        this.reset()
      } finally {
        this.ready = true
      }
    },
    async logout() {
      try {
        await authApi.logout()
      } catch {
        // 登出失败不阻塞本地清理
      }
      this.reset()
    },
    reset() {
      removeToken()
      this.token = ''
      this.user = null
    }
  }
})
