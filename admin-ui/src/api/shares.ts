import apiClient from './client'
import type {
  ApiResponse,
  PageResult,
  CreateShareRequest,
  CreateShareResponse,
  Share,
  ShareFile,
} from '@/types/api'

export async function createShare(data: CreateShareRequest): Promise<CreateShareResponse> {
  const res = await apiClient.post<ApiResponse<CreateShareResponse>>('/admin/share', data)
  return res.data.data
}

export async function listShares(userId: string, pageNum = 1, pageSize = 20): Promise<PageResult<Share>> {
  const res = await apiClient.get<ApiResponse<PageResult<Share>>>('/admin/shares', {
    headers: { 'X-User-Id': userId },
    params: { pageNum, pageSize },
  })
  return res.data.data
}

export async function revokeShare(shareId: string, userId: string): Promise<void> {
  await apiClient.post(`/admin/share/${encodeURIComponent(shareId)}/revoke`, null, {
    headers: { 'X-User-Id': userId },
  })
}

export async function getShareFiles(token: string): Promise<ShareFile[]> {
  const res = await apiClient.get<ApiResponse<ShareFile[]>>(
    `/share/${encodeURIComponent(token)}/files`
  )
  return res.data.data
}

export async function downloadShareFile(
  token: string,
  objectKey: string,
  password?: string
): Promise<Blob> {
  const headers: Record<string, string> = {}
  if (password) headers['X-Share-Password'] = password

  const res = await apiClient.get(
    `/share/${encodeURIComponent(token)}/files/${encodePath(objectKey)}`,
    {
      headers,
      responseType: 'blob',
    }
  )
  return res.data
}

function encodePath(path: string): string {
  return path
    .split('/')
    .map((segment) => encodeURIComponent(segment))
    .join('/')
}
