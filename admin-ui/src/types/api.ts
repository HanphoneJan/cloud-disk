// --- Generic API Response ---
export interface ApiResponse<T> {
  code: number
  data: T
  message?: string
}

// --- Pagination ---
export interface PageResult<T> {
  list: T[]
  total: number
  pageNum: number
  pageSize: number
  totalPages: number
}

// --- Auth ---
export interface LoginRequest {
  username: string
  password: string
}

export interface LoginResponse {
  token: string
  userId: string
  username: string
}

export interface UserInfo {
  id: string
  username: string
  totalSpace: number
  usedSpace: number
}

// --- Buckets ---
export interface Bucket {
  Name: string
  CreationDate: string
  ObjectCount: string
  TotalSize: string
  StorageType?: 'MINIO' | 'LOCAL' | 'OSS'
}

// --- Objects ---
export interface ObjectFile {
  id: string
  key: string
  size: number
  etag: string
  contentType: string
  lastModified: string
}

export interface ObjectListResponse {
  files: ObjectFile[]
  folders: string[]
  isTruncated: boolean
  nextContinuationToken: string | null
}

export interface ObjectListParams {
  bucketName: string
  prefix?: string
  delimiter?: string
  maxKeys?: number
  continuationToken?: string
}

// --- Shares ---
export interface CreateShareRequest {
  bucketName: string
  objectKeys: string[]
  password?: string
  expireMinutes?: number
  maxDownloads?: number
}

export interface CreateShareResponse {
  token: string
  expireAt: string
  maxDownloads: number
}

export interface Share {
  id: string
  token: string
  objectKeys: string[]
  status: 'active' | 'revoked' | 'expired'
  expireAt: string
  currentDownloads: number
  maxDownloads: number
  createdAt: string
}

export interface ShareFile {
  objectKey: string
  size: number
  contentType: string
  etag: string
}

// --- Recycle Bin ---
export interface RecycleItem {
  id: string
  objectKey: string
  size: number
  updatedAt: string
}

// --- Multipart Upload ---
export interface UploadPart {
  partNumber: number
  etag: string
}

// --- Upload Response with Instant Upload ---
export interface UploadInitResponse {
  objectKey: string
  etag: string
  instant: boolean
}

// --- Presigned URL ---
export interface PresignedUrlRequest {
  bucket: string
  objectKey: string
  method?: 'GET' | 'PUT'
  expiry?: number
}

export interface PresignedUrlResponse {
  url: string
  method: string
  expiresIn: number
  bucket: string
  objectKey: string
}
