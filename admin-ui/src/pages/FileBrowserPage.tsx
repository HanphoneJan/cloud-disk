import { useState, useCallback, useRef } from 'react'
import SparkMD5 from 'spark-md5'
import { useParams, useNavigate } from '@tanstack/react-router'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import {
  listObjects,
  uploadFile,
  downloadFile,
  deleteObject,
  deleteObjects,
  initiateMultipartUpload,
  uploadPart,
  completeMultipartUpload,
  abortMultipartUpload,
  encodePath,
} from '@/api/objects'
import { getBaseUrl } from '@/api/base-url'
import type { ObjectFile } from '@/types/api'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Badge } from '@/components/ui/badge'
import { Checkbox } from '@/components/ui/checkbox'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Progress } from '@/components/ui/progress'
import { cn, formatBytes, formatRelativeTime } from '@/lib/utils'
import {
  Folder,
  File,
  Upload,
  Download,
  Trash2,
  Share2,
  HardDrive,
  Plus,
  Search,
  MoreHorizontal,
  ChevronRight,
  Home,
  FolderOpen,
  Loader2,
  AlertCircle,
  X,
  Link2,
  Copy,
} from 'lucide-react'
import CreateShareDialog from '@/components/CreateShareDialog'
import PresignedUrlDialog from '@/components/PresignedUrlDialog'
import CopyObjectDialog from '@/components/CopyObjectDialog'

const MULTIPART_THRESHOLD = 5 * 1024 * 1024 // 5 MB
const CONCURRENCY = 3

export default function FileBrowserPage() {
  const params = useParams({ strict: false }) as { bucket?: string }
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { t } = useTranslation()

  const bucket = params.bucket ?? ''
  const [prefix, setPrefix] = useState('')
  const [search, setSearch] = useState('')
  const fileInputRef = useRef<HTMLInputElement>(null)

  // Upload state
  const [uploading, setUploading] = useState(false)
  const [uploadProgress, setUploadProgress] = useState(0)
  const [uploadFileName, setUploadFileName] = useState('')
  const [totalFiles, setTotalFiles] = useState(0)
  const [completedFiles, setCompletedFiles] = useState(0)
  const [isComputingHash, setIsComputingHash] = useState(false)
  const [instantUploadHit, setInstantUploadHit] = useState(false)

  // Create folder dialog
  const [newFolderName, setNewFolderName] = useState('')
  const [showNewFolder, setShowNewFolder] = useState(false)

  // Delete confirmation
  const [deleteTarget, setDeleteTarget] = useState<string | null>(null)

  // Share dialog
  const [shareTarget, setShareTarget] = useState<string[] | null>(null)

  // Presign dialog
  const [presignTarget, setPresignTarget] = useState<string | null>(null)

  // Copy dialog
  const [copyTarget, setCopyTarget] = useState<string | null>(null)

  // Error
  const [error, setError] = useState<string | null>(null)

  // Pagination state
  const [allFiles, setAllFiles] = useState<ObjectFile[]>([])
  const [allFolders, setAllFolders] = useState<string[]>([])
  const [continuationToken, setContinuationToken] = useState<string | null>(null)
  const [hasMore, setHasMore] = useState(false)
  const [loadingMore, setLoadingMore] = useState(false)

  // Selection state
  const [selectedKeys, setSelectedKeys] = useState<Set<string>>(new Set())
  const isAllSelected = allFiles.length > 0 && selectedKeys.size === allFiles.length

  const toggleSelectAll = useCallback(() => {
    if (isAllSelected) {
      setSelectedKeys(new Set())
    } else {
      setSelectedKeys(new Set(allFiles.map((f) => f.key)))
    }
  }, [allFiles, isAllSelected])

  const toggleSelect = useCallback((key: string) => {
    setSelectedKeys((prev) => {
      const next = new Set(prev)
      if (next.has(key)) next.delete(key)
      else next.add(key)
      return next
    })
  }, [])

  const {
    data: objectData,
    isLoading: objectsLoading,
    isError: objectsError,
    refetch: refetchObjects,
  } = useQuery({
    queryKey: ['objects', bucket, prefix],
    queryFn: async () => {
      const result = await listObjects({
        bucketName: bucket,
        prefix: prefix || undefined,
        delimiter: '/',
        maxKeys: 1000,
      })
      // Reset accumulated data on fresh load
      setAllFiles(result.files)
      setAllFolders(result.folders)
      setContinuationToken(result.nextContinuationToken)
      setHasMore(result.isTruncated)
      setSelectedKeys(new Set()) // Reset selection
      return result
    },
    enabled: !!bucket,
  })

  // Batch delete
  const [showBatchDelete, setShowBatchDelete] = useState(false)
  const batchDeleteMutation = useMutation({
    mutationFn: () => deleteObjects(bucket, Array.from(selectedKeys)),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['objects', bucket, prefix] })
      setSelectedKeys(new Set())
      setShowBatchDelete(false)
    },
  })

  // Load more function
  const loadMore = useCallback(async () => {
    if (!bucket || !hasMore || loadingMore) return
    setLoadingMore(true)
    try {
      const result = await listObjects({
        bucketName: bucket,
        prefix: prefix || undefined,
        delimiter: '/',
        maxKeys: 1000,
        continuationToken: continuationToken || undefined,
      })
      setAllFiles((prev) => [...prev, ...result.files])
      setAllFolders((prev) => [...prev, ...result.folders])
      setContinuationToken(result.nextContinuationToken)
      setHasMore(result.isTruncated)
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : t('error.failedToLoad')
      setError(msg)
    } finally {
      setLoadingMore(false)
    }
  }, [bucket, prefix, continuationToken, hasMore, loadingMore, t])

  const deleteMutation = useMutation({
    mutationFn: (key: string) => deleteObject(bucket, key),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['objects', bucket, prefix] })
      setDeleteTarget(null)
    },
  })

  // Navigate into folder
  const navigateToFolder = useCallback(
    (folder: string) => {
      setPrefix(folder)
      setSearch('')
    },
    []
  )

  // Navigate up
  const navigateUp = useCallback(() => {
    if (!prefix) return
    const parts = prefix.split('/').filter(Boolean)
    parts.pop()
    setPrefix(parts.length > 0 ? parts.join('/') + '/' : '')
    setSearch('')
  }, [prefix])

  // Breadcrumbs
  const breadcrumbs = prefix
    ? prefix.split('/').filter(Boolean)
    : []

  // Compute MD5 hash for a file
  const computeMD5 = useCallback(async (file: File): Promise<string> => {
    return new Promise((resolve, reject) => {
      const spark = new SparkMD5.ArrayBuffer()
      const reader = new FileReader()
      const chunkSize = 2097152 // 2MB chunks
      let cursor = 0

      reader.onerror = () => reject(new Error('Failed to read file'))
      reader.onload = (e) => {
        if (!e.target?.result) return
        spark.append(e.target.result as ArrayBuffer)
        cursor += chunkSize
        if (cursor < file.size) {
          readNext()
        } else {
          resolve(spark.end())
        }
      }

      const readNext = () => {
        const blob = file.slice(cursor, cursor + chunkSize)
        reader.readAsArrayBuffer(blob)
      }

      readNext()
    })
  }, [])

  // Upload a single file, return success status
  const uploadSingleFile = useCallback(
    async (file: File, objectKey: string): Promise<boolean> => {
      try {
        setInstantUploadHit(false)

        if (file.size > MULTIPART_THRESHOLD) {
          // Large file: multipart upload with MD5 on the first part for instant upload check
          // Note: For multipart, backend checks MD5 at complete time
          const uploadId = await initiateMultipartUpload(bucket, objectKey)
          const chunkSize = 5 * 1024 * 1024
          const totalParts = Math.ceil(file.size / chunkSize)
          const parts: { partNumber: number; etag: string }[] = []

          let completedParts = 0
          const updateProgress = () => {
            completedParts++
            setUploadProgress(Math.round((completedParts / totalParts) * 100))
          }

          for (let i = 0; i < totalParts; i += CONCURRENCY) {
            const batch: Promise<void>[] = []
            for (let j = i; j < Math.min(i + CONCURRENCY, totalParts); j++) {
              const start = j * chunkSize
              const end = Math.min(start + chunkSize, file.size)
              const chunk = file.slice(start, end)
              const partNumber = j + 1

              batch.push(
                uploadPart(bucket, objectKey, uploadId, partNumber, chunk).then(
                  (etag) => {
                    parts.push({ partNumber, etag: etag.replace(/^"|"$/g, '') })
                    updateProgress()
                  }
                )
              )
            }
            await Promise.all(batch)
          }

          parts.sort((a, b) => a.partNumber - b.partNumber)
          await completeMultipartUpload(bucket, objectKey, uploadId, parts)
        } else {
          // Small file: compute MD5 first, then upload with header
          setIsComputingHash(true)
          const md5Hash = await computeMD5(file)
          setIsComputingHash(false)

          // Upload with MD5 header
          const result = await uploadFile(bucket, objectKey, file, file.type || 'application/octet-stream', md5Hash)

          if (result.instant) {
            setInstantUploadHit(true)
            setUploadProgress(100)
            // Show instant upload success briefly
            setTimeout(() => setInstantUploadHit(false), 2000)
            return true
          }

          // Normal upload via XHR for progress tracking
          const xhr = new XMLHttpRequest()
          const token = localStorage.getItem('auth-token') ?? ''
          await new Promise<void>((resolve, reject) => {
            xhr.open(
              'PUT',
              `${getBaseUrl()}/${encodeURIComponent(bucket)}/${encodePath(objectKey)}`
            )
            xhr.setRequestHeader('Authorization', `Bearer ${token}`)
            xhr.setRequestHeader('Content-Type', file.type || 'application/octet-stream')
            xhr.setRequestHeader('x-cloud-disk-md5', md5Hash)
            xhr.upload.onprogress = (e) => {
              if (e.lengthComputable) {
                setUploadProgress(Math.round((e.loaded / e.total) * 100))
              }
            }
            xhr.onload = () => {
              if (xhr.status >= 200 && xhr.status < 300) resolve()
              else reject(new Error(`Upload failed: ${xhr.status}`))
            }
            xhr.onerror = () => reject(new Error(t('error.networkError')))
            xhr.send(file)
          })
        }
        return true
      } catch (err: unknown) {
        setIsComputingHash(false)
        const msg = err instanceof Error ? err.message : t('error.uploadFailed')
        setError(msg)
        return false
      }
    },
    [bucket, computeMD5, t]
  )

  // Handle multi-file upload
  const handleUpload = useCallback(
    async (files: File[]) => {
      if (!bucket || files.length === 0) return
      setUploading(true)
      setTotalFiles(files.length)
      setCompletedFiles(0)
      setError(null)
      setIsComputingHash(false)
      setInstantUploadHit(false)

      let successCount = 0
      for (let i = 0; i < files.length; i++) {
        const file = files[i]
        setUploadFileName(file.name)
        setUploadProgress(0)
        setInstantUploadHit(false)

        const objectKey = prefix ? prefix + file.name : file.name
        const ok = await uploadSingleFile(file, objectKey)
        if (ok) successCount++
        setCompletedFiles(i + 1)
      }

      setUploading(false)
      setUploadFileName('')
      setUploadProgress(0)
      setTotalFiles(0)
      setCompletedFiles(0)
      setIsComputingHash(false)
      setInstantUploadHit(false)

      if (successCount > 0) {
        queryClient.invalidateQueries({ queryKey: ['objects', bucket, prefix] })
      }
    },
    [bucket, prefix, queryClient, uploadSingleFile]
  )

  // Handle download
  const handleDownload = useCallback(
    async (key: string) => {
      if (!bucket) return
      try {
        const blob = await downloadFile(bucket, key)
        const url = URL.createObjectURL(blob)
        const a = document.createElement('a')
        a.href = url
        a.download = key.split('/').pop() ?? key
        document.body.appendChild(a)
        a.click()
        document.body.removeChild(a)
        URL.revokeObjectURL(url)
      } catch (err: unknown) {
        const msg = err instanceof Error ? err.message : t('error.downloadFailed')
        setError(msg)
      }
    },
    [bucket]
  )

  // Create folder
  const handleCreateFolder = useCallback(async () => {
    if (!bucket || !newFolderName.trim()) return
    const folderKey = prefix
      ? prefix + newFolderName.trim() + '/'
      : newFolderName.trim() + '/'
    try {
      await uploadFile(bucket, folderKey, new Blob([]), 'application/x-directory')
      queryClient.invalidateQueries({ queryKey: ['objects', bucket, prefix] })
      setNewFolderName('')
      setShowNewFolder(false)
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : t('error.uploadFailed')
      setError(msg)
    }
  }, [bucket, prefix, newFolderName, queryClient])

  // Filter files by search
  const files = objectData?.files ?? []
  const folders = objectData?.folders ?? []
  const filteredFiles = search
    ? files.filter((f) =>
        f.key.toLowerCase().includes(search.toLowerCase())
      )
    : files

  return (
    <div className="space-y-4">
      {/* Error toast */}
      {error && (
        <div className="flex items-center justify-between gap-2 p-3 rounded-lg bg-destructive/10 text-destructive text-sm">
          <div className="flex items-center gap-2">
            <AlertCircle className="h-4 w-4 shrink-0" />
            <span>{error}</span>
          </div>
          <Button variant="ghost" size="icon" onClick={() => setError(null)}>
            <X className="h-4 w-4" />
          </Button>
        </div>
      )}

      {/* Header */}
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2">
          <HardDrive className="w-5 h-5 text-slate-500" />
          <h1 className="text-xl font-bold">{bucket}</h1>
        </div>
        <div className="flex items-center gap-2">
          <Button
            variant="outline"
            size="sm"
            onClick={() => setShowNewFolder(true)}
          >
            <Plus className="w-4 h-4" />
            {t('button.newFolder')}
          </Button>
          <Button size="sm" onClick={() => fileInputRef.current?.click()}>
            <Upload className="w-4 h-4" />
            {t('button.upload')}
          </Button>
          <input
            ref={fileInputRef}
            type="file"
            multiple
            className="hidden"
            onChange={(e) => {
              const files = Array.from(e.target.files ?? [])
              if (files.length > 0) handleUpload(files)
              e.target.value = ''
            }}
          />
        </div>
      </div>

      {/* Upload progress */}
      {uploading && (
        <div className="p-4 rounded-lg border border-slate-200 bg-white space-y-2">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2 text-sm">
              {isComputingHash ? (
                <>
                  <Loader2 className="w-4 h-4 animate-spin" />
                  <span>{t('status.computingHash')} {uploadFileName}</span>
                </>
              ) : instantUploadHit ? (
                <>
                  <span className="text-green-600 font-medium">✓</span>
                  <span className="text-green-600">{t('status.instantUpload')}</span>
                </>
              ) : (
                <>
                  <Loader2 className="w-4 h-4 animate-spin" />
                  <span>{t('status.uploading')} {uploadFileName}</span>
                </>
              )}
              {totalFiles > 1 && (
                <span className="text-slate-400">
                  ({completedFiles}/{totalFiles})
                </span>
              )}
            </div>
            <span className="text-sm font-medium">{instantUploadHit ? '100%' : `${uploadProgress}%`}</span>
          </div>
          {!isComputingHash && !instantUploadHit && <Progress value={uploadProgress} />}
        </div>
      )}

      {/* Breadcrumbs + Search + Selection Info */}
      <div className="flex items-center justify-between gap-4">
        <div className="flex items-center gap-2">
          {selectedKeys.size > 0 ? (
            <div className="flex items-center gap-2 text-sm">
              <span className="font-medium text-primary">
                {t('shares.fileCount', { count: selectedKeys.size })}
              </span>
              <Button
                variant="destructive"
                size="sm"
                onClick={() => setShowBatchDelete(true)}
                className="h-8 px-2"
              >
                <Trash2 className="w-3.5 h-3.5 mr-1" />
                {t('button.batchDelete')}
              </Button>
              <Button
                variant="ghost"
                size="sm"
                onClick={() => setSelectedKeys(new Set())}
                className="h-8 px-2"
              >
                {t('button.deselectAll')}
              </Button>
            </div>
          ) : (
            <div className="flex items-center gap-1 text-sm">
              <button
                onClick={() => {
                  setPrefix('')
                  setSearch('')
                }}
                className="flex items-center gap-1 px-2 py-1 rounded hover:bg-slate-200 transition-colors"
              >
                <Home className="w-3.5 h-3.5" />
                {bucket}
              </button>
              {breadcrumbs.map((crumb, i) => {
                const crumbPath =
                  breadcrumbs.slice(0, i + 1).join('/') + '/'
                return (
                  <span key={crumbPath} className="flex items-center gap-1">
                    <ChevronRight className="w-3.5 h-3.5 text-slate-400" />
                    <button
                      onClick={() => {
                        setPrefix(crumbPath)
                        setSearch('')
                      }}
                      className="px-2 py-1 rounded hover:bg-slate-200 transition-colors max-w-[200px] truncate"
                    >
                      {crumb}
                    </button>
                  </span>
                )
              })}
            </div>
          )}
        </div>

        <div className="relative w-64">
          <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
          <Input
            placeholder={t('pages:fileBrowser.searchPlaceholder')}
            value={search}
            onChange={(e) => setSearch(e.target.value)}
            className="pl-8"
          />
        </div>
      </div>

      {/* File table */}
      <div className="rounded-lg border border-slate-200 bg-white overflow-hidden">
        {objectsLoading ? (
          <div className="flex items-center justify-center py-16 text-slate-400">
            <Loader2 className="w-6 h-6 animate-spin mr-2" />
            {t('status.loading')}
          </div>
        ) : objectsError ? (
          <div className="flex flex-col items-center justify-center py-16 text-slate-400">
            <AlertCircle className="w-8 h-8 mb-2" />
            <p className="text-sm">{t('error.failedToLoad')}</p>
            <Button variant="outline" size="sm" className="mt-2" onClick={() => refetchObjects()}>
              {t('button.retry')}
            </Button>
          </div>
        ) : allFolders.length === 0 && filteredFiles.length === 0 && !prefix ? (
          <div className="flex flex-col items-center justify-center py-16 text-slate-400">
            <FolderOpen className="w-12 h-12 mb-3 text-slate-300" />
            <p className="text-sm font-medium">{t('pages:fileBrowser.bucketEmpty')}</p>
            <p className="text-xs mt-1">{t('pages:fileBrowser.bucketEmptyHint')}</p>
          </div>
        ) : (
          <table className="w-full">
            <thead>
              <tr className="border-b border-slate-200 bg-slate-50">
                <th className="w-10 px-4 py-2.5">
                  <Checkbox
                    checked={isAllSelected}
                    onCheckedChange={toggleSelectAll}
                  />
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5">
                  {t('table.name')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden sm:table-cell">
                  {t('table.size')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden md:table-cell">
                  {t('table.type')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden lg:table-cell">
                  {t('table.modified')}
                </th>
                <th className="w-10 px-2 py-2.5" />
              </tr>
            </thead>
            <tbody>
              {/* Up button */}
              {prefix && (
                <tr
                  className="border-b border-slate-100 hover:bg-slate-50 cursor-pointer transition-colors"
                  onClick={navigateUp}
                >
                  <td className="px-4 py-2.5" />
                  <td className="px-4 py-2.5" colSpan={4}>
                    <div className="flex items-center gap-2 text-sm text-slate-600">
                      <Folder className="w-4 h-4 text-slate-400" />
                      ..
                    </div>
                  </td>
                </tr>
              )}

              {/* Folders */}
              {allFolders.map((folder) => (
                <tr
                  key={folder}
                  className="border-b border-slate-100 hover:bg-slate-50 cursor-pointer transition-colors"
                  onClick={() => navigateToFolder(folder)}
                >
                  <td className="px-4 py-2.5" onClick={(e) => e.stopPropagation()}>
                    <Checkbox
                      checked={selectedKeys.has(folder)}
                      onCheckedChange={() => toggleSelect(folder)}
                    />
                  </td>
                  <td className="px-4 py-2.5">
                    <div className="flex items-center gap-2 text-sm">
                      <Folder className="w-4 h-4 text-amber-500 shrink-0" />
                      <span className="font-medium truncate max-w-[300px] text-slate-700">
                        {folder.replace(prefix, '').replace(/\/$/, '')}
                      </span>
                    </div>
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-400 hidden sm:table-cell">
                    -
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-400 hidden md:table-cell">
                    {t('pages:fileBrowser.folderLabel', 'Folder')}
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-400 hidden lg:table-cell">
                    -
                  </td>
                  <td className="px-2 py-2.5">
                    <FileContextMenu
                      objectKey={folder}
                      isFolder
                      onDownload={() => {}}
                      onDelete={() => setDeleteTarget(folder)}
                      onShare={() => setShareTarget([folder])}
                      onPresign={() => setPresignTarget(folder)}
                      onCopy={() => setCopyTarget(folder)}
                    />
                  </td>
                </tr>
              ))}

              {/* Files */}
              {filteredFiles.map((file) => (
                <tr
                  key={file.id ?? file.key}
                  className="border-b border-slate-100 hover:bg-slate-50 transition-colors"
                >
                  <td className="px-4 py-2.5">
                    <Checkbox
                      checked={selectedKeys.has(file.key)}
                      onCheckedChange={() => toggleSelect(file.key)}
                    />
                  </td>
                  <td className="px-4 py-2.5">
                    <div className="flex items-center gap-2 text-sm">
                      <File className="w-4 h-4 text-blue-500 shrink-0" />
                      <span className="truncate max-w-[300px] text-slate-700">
                        {file.key.replace(prefix, '')}
                      </span>
                    </div>
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-600 hidden sm:table-cell">
                    {formatBytes(file.size)}
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-400 hidden md:table-cell max-w-[120px] truncate">
                    {file.contentType || '-'}
                  </td>
                  <td className="px-4 py-2.5 text-sm text-slate-400 hidden lg:table-cell">
                    {formatRelativeTime(file.lastModified)}
                  </td>
                  <td className="px-2 py-2.5">
                    <FileContextMenu
                      objectKey={file.key}
                      onDownload={() => handleDownload(file.key)}
                      onDelete={() => setDeleteTarget(file.key)}
                      onShare={() => setShareTarget([file.key])}
                      onPresign={() => setPresignTarget(file.key)}
                      onCopy={() => setCopyTarget(file.key)}
                    />
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      {/* Pagination Load More */}
      {hasMore && (
        <div className="flex justify-center py-4">
          <Button
            variant="outline"
            onClick={loadMore}
            disabled={loadingMore}
            className="w-full max-w-xs"
          >
            {loadingMore ? (
              <>
                <Loader2 className="w-4 h-4 mr-2 animate-spin" />
                {t('status.loadingMore')}
              </>
            ) : (
              t('button.loadMore')
            )}
          </Button>
        </div>
      )}

      {/* Create folder dialog */}
      <Dialog open={showNewFolder} onOpenChange={setShowNewFolder}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('pages:fileBrowser.createFolderTitle')}</DialogTitle>
            <DialogDescription>
              {t('pages:fileBrowser.createFolderDesc')}
            </DialogDescription>
          </DialogHeader>
          <Input
            placeholder={t('pages:fileBrowser.folderPlaceholder')}
            value={newFolderName}
            onChange={(e) => setNewFolderName(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Enter') handleCreateFolder()
            }}
            autoFocus
          />
          <DialogFooter>
            <Button variant="outline" onClick={() => setShowNewFolder(false)}>
              {t('button.cancel')}
            </Button>
            <Button onClick={handleCreateFolder} disabled={!newFolderName.trim()}>
              {t('button.create')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* Delete confirmation */}
      <Dialog open={!!deleteTarget} onOpenChange={() => setDeleteTarget(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('pages:fileBrowser.deleteDialogTitle')}</DialogTitle>
            <DialogDescription>
              {t('pages:fileBrowser.deleteDialogDesc')}{' '}
              <span className="font-medium text-foreground">
                {deleteTarget?.split('/').pop() ?? deleteTarget}
              </span>
              ? {t('pages:fileBrowser.deleteDialogNote')}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setDeleteTarget(null)}>
              {t('button.cancel')}
            </Button>
            <Button
              variant="destructive"
              onClick={() => {
                if (deleteTarget) deleteMutation.mutate(deleteTarget)
              }}
              disabled={deleteMutation.isPending}
            >
              {deleteMutation.isPending ? t('status.deleting') : t('button.delete')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* Share dialog */}
      {shareTarget && (
        <CreateShareDialog
          bucketName={bucket}
          objectKeys={shareTarget}
          open={!!shareTarget}
          onClose={() => setShareTarget(null)}
        />
      )}

      {/* Presign dialog */}
      {presignTarget && (
        <PresignedUrlDialog
          bucketName={bucket}
          objectKey={presignTarget}
          open={!!presignTarget}
          onClose={() => setPresignTarget(null)}
        />
      )}

      {/* Copy dialog */}
      {copyTarget && (
        <CopyObjectDialog
          bucketName={bucket}
          objectKey={copyTarget}
          open={!!copyTarget}
          onClose={() => setCopyTarget(null)}
          onSuccess={() => queryClient.invalidateQueries({ queryKey: ['objects', bucket, prefix] })}
        />
      )}

      {/* Batch delete confirmation */}
      <Dialog open={showBatchDelete} onOpenChange={setShowBatchDelete}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('button.batchDelete')}</DialogTitle>
            <DialogDescription>
              {t('confirm.batchDeleteWarning', { count: selectedKeys.size })}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setShowBatchDelete(false)}>
              {t('button.cancel')}
            </Button>
            <Button
              variant="destructive"
              onClick={() => batchDeleteMutation.mutate()}
              disabled={batchDeleteMutation.isPending}
            >
              {batchDeleteMutation.isPending ? t('status.deleting') : t('button.delete')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}

// Context menu for files/folders
function FileContextMenu({
  objectKey: _objectKey,
  isFolder,
  onDownload,
  onDelete,
  onShare,
  onPresign,
  onCopy,
}: {
  objectKey: string
  isFolder?: boolean
  onDownload: () => void
  onDelete: () => void
  onShare: () => void
  onPresign: () => void
  onCopy: () => void
}) {
  const { t } = useTranslation()
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon" className="h-8 w-8">
          <MoreHorizontal className="w-4 h-4" />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {!isFolder && (
          <DropdownMenuItem onClick={onDownload}>
            <Download className="w-4 h-4" />
            {t('contextMenu.download')}
          </DropdownMenuItem>
        )}
        <DropdownMenuItem onClick={onShare}>
          <Share2 className="w-4 h-4" />
          {t('contextMenu.share')}
        </DropdownMenuItem>
        {!isFolder && (
          <DropdownMenuItem onClick={onPresign}>
            <Link2 className="w-4 h-4" />
            {t('contextMenu.presign')}
          </DropdownMenuItem>
        )}
        {!isFolder && (
          <DropdownMenuItem onClick={onCopy}>
            <Copy className="w-4 h-4" />
            {t('contextMenu.copyTo')}
          </DropdownMenuItem>
        )}
        <DropdownMenuSeparator />
        <DropdownMenuItem
          className="text-destructive focus:text-destructive"
          onClick={onDelete}
        >
          <Trash2 className="w-4 h-4" />
          {t('contextMenu.delete')}
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
