import apiClient from './client'
import type { ApiResponse, RecycleItem } from '@/types/api'

export async function listRecycle(): Promise<RecycleItem[]> {
  const res = await apiClient.get<ApiResponse<RecycleItem[]>>('/admin/recycle')
  return res.data.data
}

export async function restoreRecycleItem(id: string): Promise<void> {
  await apiClient.post(`/admin/recycle/${encodeURIComponent(id)}/restore`)
}

export async function deleteRecycleItem(id: string, userId: string): Promise<void> {
  await apiClient.delete(`/admin/recycle/${encodeURIComponent(id)}`, {
    headers: { 'X-User-Id': userId },
  })
}

export async function emptyRecycle(userId: string): Promise<void> {
  await apiClient.delete('/admin/recycle', {
    headers: { 'X-User-Id': userId },
  })
}
