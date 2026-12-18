import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { getToken, setToken, removeToken } from '@/utils/auth'
import { login as loginApi, getUserInfo as getUserInfoApi, logout as logoutApi } from '@/api/auth'

export const useUserStore = defineStore('user', () => {
  const token = ref(getToken() || '')
  const userInfo = ref<any>(null)
  const roles = ref<string[]>([])

  const isLoggedIn = computed(() => !!token.value)

  /**
   * User login function
   */
  async function login(username: string, password: string, remember = true) {
    const res = await loginApi({ username, password })
    if (res.data) {
      token.value = res.data.token
      setToken(res.data.token, remember)
    }
    return res.data
  }

  /**
   * Get current user information
   */
  async function getUserInfo() {
    if (!token.value) return
    const res = await getUserInfoApi()
    if (res.data) {
      userInfo.value = res.data
      roles.value = [res.data.role]
    }
    return res.data
  }

  /**
   * User logout function：先调用后端将当前 Token 加入黑名单，再清理本地状态
   */
  async function logout() {
    if (token.value) {
      try {
        await logoutApi()
      } catch {
        // 网络/Token 已失效时仍允许本地登出
      }
    }
    token.value = ''
    userInfo.value = null
    roles.value = []
    removeToken()
  }

  return { token, userInfo, roles, isLoggedIn, login, getUserInfo, logout }
})
