import apiClient from './client'
import type { ApiResponse, LoginRequest, LoginResponse, UserInfo } from '@/types/api'

export async function login(data: LoginRequest): Promise<LoginResponse> {
  const res = await apiClient.post<ApiResponse<LoginResponse>>('/login', data)
  return res.data.data
}

export async function getMe(userId: string): Promise<UserInfo> {
  const res = await apiClient.get<ApiResponse<UserInfo>>('/me', {
    headers: { 'X-User-Id': userId },
  })
  return res.data.data
}

export async function logout(): Promise<void> {
  await apiClient.post('/logout')
}
