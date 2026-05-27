import apiClient from './client'
import type { ApiResponse, PageResult, RecycleItem } from '@/types/api'

export async function listRecycle(pageNum = 1, pageSize = 20): Promise<PageResult<RecycleItem>> {
  const res = await apiClient.get<ApiResponse<PageResult<RecycleItem>>>('/admin/recycle', {
    params: { pageNum, pageSize },
  })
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
