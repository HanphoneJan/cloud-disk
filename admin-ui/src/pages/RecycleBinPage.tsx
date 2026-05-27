import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { listRecycle, restoreRecycleItem, deleteRecycleItem, emptyRecycle } from '@/api/recycle'
import { useAuthStore } from '@/stores/auth'
import { Button } from '@/components/ui/button'
import Pagination from '@/components/Pagination'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { formatBytes, formatDate } from '@/lib/utils'
import {
  Trash2,
  RotateCcw,
  AlertCircle,
  Loader2,
  File,
  Folder,
} from 'lucide-react'
import type { RecycleItem } from '@/types/api'

export default function RecycleBinPage() {
  const queryClient = useQueryClient()
  const user = useAuthStore((s) => s.user)
  const userId = user?.id ?? ''
  const { t } = useTranslation()

  const [pageNum, setPageNum] = useState(1)
  const [deleteTarget, setDeleteTarget] = useState<RecycleItem | null>(null)
  const [showEmptyAll, setShowEmptyAll] = useState(false)
  const [restoring, setRestoring] = useState<string | null>(null)

  const { data: pageResult, isLoading, isError, refetch } = useQuery({
    queryKey: ['recycle', pageNum],
    queryFn: () => listRecycle(pageNum, 20),
  })

  const items = pageResult?.list ?? []

  const restoreMutation = useMutation({
    mutationFn: (id: string) => restoreRecycleItem(id),
    onMutate: (id) => setRestoring(id),
    onSettled: () => {
      setRestoring(null)
      queryClient.invalidateQueries({ queryKey: ['recycle'] })
    },
  })

  const deleteMutation = useMutation({
    mutationFn: (id: string) => deleteRecycleItem(id, userId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['recycle'] })
      setDeleteTarget(null)
    },
  })

  const emptyMutation = useMutation({
    mutationFn: () => emptyRecycle(userId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['recycle'] })
      setShowEmptyAll(false)
    },
  })

  const isFolder = (key: string) => key.endsWith('/')

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold">{t('pages:recycleBin.title')}</h1>
        {pageResult && pageResult.total > 0 && (
          <Button
            variant="outline"
            size="sm"
            className="text-destructive hover:bg-destructive/10"
            onClick={() => setShowEmptyAll(true)}
            disabled={emptyMutation.isPending}
          >
            <Trash2 className="w-4 h-4" />
            {t('button.emptyAll')}
          </Button>
        )}
      </div>

      {isLoading ? (
        <div className="flex items-center justify-center py-16 text-slate-400">
          <Loader2 className="w-6 h-6 animate-spin mr-2" />
          {t('status.loading')}
        </div>
      ) : isError ? (
        <div className="flex flex-col items-center justify-center py-16 text-slate-400">
          <AlertCircle className="w-8 h-8 mb-2" />
          <p className="text-sm">{t('error.failedToLoad')}</p>
          <Button variant="outline" size="sm" className="mt-2" onClick={() => refetch()}>
            {t('button.retry')}
          </Button>
        </div>
      ) : !items || items.length === 0 ? (
        <div className="flex flex-col items-center justify-center py-16 text-slate-400">
          <Trash2 className="w-12 h-12 mb-3 text-slate-300" />
          <p className="text-sm font-medium">{t('empty.noRecycleItems')}</p>
          <p className="text-xs mt-1">{t('empty.noRecycleItemsHint')}</p>
        </div>
      ) : (
        <div className="rounded-lg border border-slate-200 bg-white overflow-hidden">
          <table className="w-full">
            <thead>
              <tr className="border-b border-slate-200 bg-slate-50">
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5">
                  {t('table.name')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden sm:table-cell">
                  {t('table.size')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden md:table-cell">
                  {t('table.deletedAt')}
                </th>
                <th className="text-right text-xs font-medium text-slate-500 px-4 py-2.5">
                  {t('table.actions')}
                </th>
              </tr>
            </thead>
            <tbody>
              {items.map((item) => (
                <tr
                  key={item.id}
                  className="border-b border-slate-100 hover:bg-slate-50 transition-colors"
                >
                  <td className="px-4 py-3">
                    <div className="flex items-center gap-2 text-sm">
                      {isFolder(item.objectKey) ? (
                        <Folder className="w-4 h-4 text-amber-500 shrink-0" />
                      ) : (
                        <File className="w-4 h-4 text-blue-500 shrink-0" />
                      )}
                      <span className="truncate max-w-[300px] text-slate-700">
                        {item.objectKey.split('/').pop() || item.objectKey}
                      </span>
                    </div>
                    <div className="text-xs text-slate-400 mt-0.5 pl-6 truncate max-w-[300px]">
                      {item.objectKey}
                    </div>
                  </td>
                  <td className="px-4 py-3 text-sm text-slate-600 hidden sm:table-cell">
                    {formatBytes(item.size)}
                  </td>
                  <td className="px-4 py-3 text-sm text-slate-400 hidden md:table-cell">
                    {formatDate(item.updatedAt)}
                  </td>
                  <td className="px-4 py-3">
                    <div className="flex items-center justify-end gap-1">
                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() => restoreMutation.mutate(item.id)}
                        disabled={restoring === item.id}
                      >
                        {restoring === item.id ? (
                          <Loader2 className="w-4 h-4 animate-spin" />
                        ) : (
                          <RotateCcw className="w-4 h-4" />
                        )}
                        <span className="ml-1">{t('button.restore')}</span>
                      </Button>
                      <Button
                        variant="ghost"
                        size="sm"
                        className="text-destructive hover:text-destructive"
                        onClick={() => setDeleteTarget(item)}
                      >
                        <Trash2 className="w-4 h-4" />
                        <span className="ml-1">{t('button.delete')}</span>
                      </Button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <Pagination
            pageNum={pageResult?.pageNum ?? 1}
            totalPages={pageResult?.totalPages ?? 1}
            onPageChange={setPageNum}
          />
        </div>
      )}

      {/* Permanent delete confirmation */}
      <Dialog open={!!deleteTarget} onOpenChange={() => setDeleteTarget(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('pages:recycleBin.permanentDeleteTitle')}</DialogTitle>
            <DialogDescription>
              {t('pages:recycleBin.permanentDeleteDesc')}{' '}
              <span className="font-medium text-foreground">
                {deleteTarget?.objectKey.split('/').pop() ?? deleteTarget?.objectKey}
              </span>{' '}
              {t('pages:recycleBin.permanentDeleteNote')}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setDeleteTarget(null)}>
              {t('button.cancel')}
            </Button>
            <Button
              variant="destructive"
              onClick={() => {
                if (deleteTarget) deleteMutation.mutate(deleteTarget.id)
              }}
              disabled={deleteMutation.isPending}
            >
              {deleteMutation.isPending ? t('status.deleting') : t('button.delete')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      {/* Empty all confirmation */}
      <Dialog open={showEmptyAll} onOpenChange={setShowEmptyAll}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('pages:recycleBin.emptyTitle')}</DialogTitle>
            <DialogDescription>
              {t('pages:recycleBin.emptyDesc')}{' '}
              <span className="font-medium">{pageResult?.total ?? 0}</span>{' '}
              {t('pages:recycleBin.emptyNote')}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="outline" onClick={() => setShowEmptyAll(false)}>
              {t('button.cancel')}
            </Button>
            <Button
              variant="destructive"
              onClick={() => emptyMutation.mutate()}
              disabled={emptyMutation.isPending}
            >
              {emptyMutation.isPending ? t('status.emptying') : t('button.emptyAll')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
