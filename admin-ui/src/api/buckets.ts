import apiClient from './client'
import type { ApiResponse, PageResult, Bucket } from '@/types/api'

export async function listBuckets(pageNum = 1, pageSize = 20): Promise<PageResult<Bucket>> {
  const res = await apiClient.get<ApiResponse<PageResult<Bucket>>>('/', {
    params: { pageNum, pageSize },
  })
  return res.data.data
}

export async function createBucket(name: string, userId: string, storageType?: string): Promise<void> {
  const headers: Record<string, string> = { 'X-User-Id': userId }
  if (storageType) {
    headers['X-Cloud-Storage-Type'] = storageType
  }
  await apiClient.put(`/${encodeURIComponent(name)}`, null, { headers })
}

export async function deleteBucket(name: string): Promise<void> {
  await apiClient.delete(`/${encodeURIComponent(name)}`)
}
