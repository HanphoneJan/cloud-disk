import { create } from 'zustand'
import type { UserInfo } from '@/types/api'
import { login as apiLogin, getMe, logout as apiLogout } from '@/api/auth'

interface AuthState {
  token: string | null
  user: UserInfo | null
  isAuthenticated: boolean
  isLoading: boolean
  login: (username: string, password: string) => Promise<void>
  logout: () => void
  fetchUser: () => Promise<void>
}

const initialToken = localStorage.getItem('auth-token')

export const useAuthStore = create<AuthState>((set) => ({
  token: initialToken,
  user: null,
  isAuthenticated: !!initialToken,
  isLoading: false,

  login: async (username: string, password: string) => {
    set({ isLoading: true })
    try {
      const res = await apiLogin({ username, password })
      localStorage.setItem('auth-token', res.token)
      localStorage.setItem('auth-userId', res.userId)
      set({ token: res.token, isAuthenticated: true })
      try {
        const user = await getMe(res.userId)
        set({ user })
      } catch {
        set({
          user: { id: res.userId, username: res.username, totalSpace: 0, usedSpace: 0 },
        })
      }
    } finally {
      set({ isLoading: false })
    }
  },

  logout: async () => {
    await apiLogout().catch(() => {})
    localStorage.removeItem('auth-token')
    localStorage.removeItem('auth-userId')
    set({ token: null, user: null, isAuthenticated: false })
  },

  fetchUser: async () => {
    const userId = localStorage.getItem('auth-userId')
    if (!userId) return
    try {
      const user = await getMe(userId)
      set({ user })
    } catch {
      // ignore
    }
  },
}))
