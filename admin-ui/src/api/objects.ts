import apiClient from './client'
import { getBaseUrl } from './base-url'
import type { ApiResponse, ObjectListParams, ObjectListResponse, UploadPart } from '@/types/api'

export async function listObjects(params: ObjectListParams): Promise<ObjectListResponse> {
  const searchParams = new URLSearchParams()
  searchParams.set('bucketName', params.bucketName)
  if (params.prefix) searchParams.set('prefix', params.prefix)
  if (params.delimiter) searchParams.set('delimiter', params.delimiter)
  if (params.maxKeys) searchParams.set('maxKeys', String(params.maxKeys))
  if (params.continuationToken) searchParams.set('continuationToken', params.continuationToken)

  const res = await apiClient.get<ApiResponse<ObjectListResponse>>(
    `/admin/objects?${searchParams.toString()}`
  )
  return res.data.data
}

export async function uploadFile(
  bucket: string,
  key: string,
  body: Blob | ArrayBuffer,
  contentType: string
): Promise<void> {
  await apiClient.put(`/${encodeURIComponent(bucket)}/${encodePath(key)}`, body, {
    headers: { 'Content-Type': contentType },
  })
}

export async function downloadFile(bucket: string, key: string): Promise<Blob> {
  const res = await apiClient.get(
    `/${encodeURIComponent(bucket)}/${encodePath(key)}`,
    { responseType: 'blob' }
  )
  return res.data
}

export async function deleteObject(bucket: string, key: string): Promise<void> {
  await apiClient.delete(`/${encodeURIComponent(bucket)}/${encodePath(key)}`)
}

// Multipart upload
export async function initiateMultipartUpload(
  bucket: string,
  key: string
): Promise<string> {
  const res = await apiClient.post(
    `/${encodeURIComponent(bucket)}/${encodePath(key)}?uploads`
  )
  return res.data?.data?.uploadId ?? ''
}

export async function uploadPart(
  bucket: string,
  key: string,
  uploadId: string,
  partNumber: number,
  chunk: Blob,
  onProgress?: (percent: number) => void
): Promise<string> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest()
    const url = `${getBaseUrl()}/${encodeURIComponent(bucket)}/${encodePath(key)}?partNumber=${partNumber}&uploadId=${encodeURIComponent(uploadId)}`
    xhr.open('PUT', url)
    xhr.setRequestHeader('Authorization', `Bearer ${localStorage.getItem('auth-token') ?? ''}`)
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable && onProgress) {
        onProgress(Math.round((e.loaded / e.total) * 100))
      }
    }
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) {
        const etag = xhr.getResponseHeader('ETag') ?? xhr.getResponseHeader('etag') ?? ''
        resolve(etag)
      } else {
        reject(new Error(`Upload part failed: ${xhr.status}`))
      }
    }
    xhr.onerror = () => reject(new Error('Network error'))
    xhr.send(chunk)
  })
}

export async function completeMultipartUpload(
  bucket: string,
  key: string,
  uploadId: string,
  parts: UploadPart[]
): Promise<void> {
  await apiClient.post(
    `/${encodeURIComponent(bucket)}/${encodePath(key)}?uploadId=${encodeURIComponent(uploadId)}`,
    { parts }
  )
}

export async function abortMultipartUpload(
  bucket: string,
  key: string,
  uploadId: string
): Promise<void> {
  await apiClient.delete(
    `/${encodeURIComponent(bucket)}/${encodePath(key)}?uploadId=${encodeURIComponent(uploadId)}`
  )
}

export function encodePath(path: string): string {
  return path
    .split('/')
    .map((segment) => encodeURIComponent(segment))
    .join('/')
}
