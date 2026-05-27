import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { listShares, revokeShare } from '@/api/shares'
import { useAuthStore } from '@/stores/auth'
import { Button } from '@/components/ui/button'
import { Badge } from '@/components/ui/badge'
import { Input } from '@/components/ui/input'
import Pagination from '@/components/Pagination'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { formatDate, formatRelativeTime } from '@/lib/utils'
import {
  Share2,
  Copy,
  Check,
  Ban,
  Loader2,
  AlertCircle,
  Search,
  Clock,
} from 'lucide-react'
import type { Share } from '@/types/api'

export default function ShareListPage() {
  const queryClient = useQueryClient()
  const user = useAuthStore((s) => s.user)
  const userId = user?.id ?? ''
  const { t } = useTranslation()

  const [search, setSearch] = useState('')
  const [pageNum, setPageNum] = useState(1)
  const [revokeTarget, setRevokeTarget] = useState<Share | null>(null)
  const [copiedToken, setCopiedToken] = useState<string | null>(null)

  const { data: pageResult, isLoading, isError, refetch } = useQuery({
    queryKey: ['shares', userId, pageNum],
    queryFn: () => listShares(userId, pageNum, 20),
    enabled: !!userId,
  })

  const shares = pageResult?.list ?? []

  const revokeMutation = useMutation({
    mutationFn: (shareId: string) => revokeShare(shareId, userId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['shares', userId] })
      setRevokeTarget(null)
    },
  })

  const handlePageChange = (page: number) => {
    setPageNum(page)
  }

  const handleCopy = (token: string) => {
    navigator.clipboard.writeText(`${window.location.origin}/s/${token}`)
    setCopiedToken(token)
    setTimeout(() => setCopiedToken(null), 2000)
  }

  const filtered = shares?.filter((s: Share) => {
    if (!search) return true
    const q = search.toLowerCase()
    return (
      s.token.toLowerCase().includes(q) ||
      s.objectKeys?.some((k) => k.toLowerCase().includes(q))
    )
  })

  const statusVariant = (status: string): 'default' | 'secondary' | 'destructive' | 'outline' => {
    switch (status) {
      case 'active':
        return 'default' as const
      case 'revoked':
        return 'secondary' as const
      case 'expired':
        return 'destructive' as const
      default:
        return 'outline' as const
    }
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold">{t('pages:shares.title')}</h1>
      </div>

      <div className="relative max-w-sm">
        <Search className="absolute left-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-slate-400" />
        <Input
          placeholder={t('pages:shares.searchPlaceholder')}
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          className="pl-8"
        />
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
      ) : !filtered || filtered.length === 0 ? (
        <div className="flex flex-col items-center justify-center py-16 text-slate-400">
          <Share2 className="w-12 h-12 mb-3 text-slate-300" />
          <p className="text-sm font-medium">{t('empty.noShares')}</p>
          <p className="text-xs mt-1">{t('empty.noSharesHint')}</p>
        </div>
      ) : (
        <div className="rounded-lg border border-slate-200 bg-white overflow-hidden">
          <table className="w-full">
            <thead>
              <tr className="border-b border-slate-200 bg-slate-50">
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5">
                  {t('table.token')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden sm:table-cell">
                  {t('table.files')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden md:table-cell">
                  {t('table.status')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden lg:table-cell">
                  {t('table.downloads')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden lg:table-cell">
                  {t('table.expires')}
                </th>
                <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden xl:table-cell">
                  {t('table.created')}
                </th>
                <th className="w-10 px-2 py-2.5" />
              </tr>
            </thead>
            <tbody>
              {filtered.map((s: Share) => (
                <tr
                  key={s.id ?? s.token}
                  className="border-b border-slate-100 hover:bg-slate-50 transition-colors"
                >
                  <td className="px-4 py-3">
                    <div className="flex items-center gap-2">
                      <button
                        onClick={() => handleCopy(s.token)}
                        className="font-mono text-xs text-primary hover:underline truncate max-w-[160px]"
                        title={s.token}
                      >
                        {s.token.substring(0, 16)}...
                      </button>
                      <button
                        onClick={() => handleCopy(s.token)}
                        className="shrink-0 text-slate-400 hover:text-slate-600"
                      >
                        {copiedToken === s.token ? (
                          <Check className="w-3.5 h-3.5 text-green-500" />
                        ) : (
                          <Copy className="w-3.5 h-3.5" />
                        )}
                      </button>
                    </div>
                  </td>
                  <td className="px-4 py-3 hidden sm:table-cell">
                    <div className="text-sm text-slate-600">
                      {t('pages:shares.fileCount', { count: s.objectKeys?.length ?? 0 })}
                      {s.objectKeys?.slice(0, 2).map((k: string) => (
                        <div key={k} className="text-xs text-slate-400 truncate max-w-[200px]">
                          {k.split('/').pop()}
                        </div>
                      ))}
                      {(s.objectKeys?.length ?? 0) > 2 && (
                        <div className="text-xs text-slate-400">
                          {t('pages:shares.moreFiles', { count: s.objectKeys.length - 2 })}
                        </div>
                      )}
                    </div>
                  </td>
                  <td className="px-4 py-3 hidden md:table-cell">
                    <Badge variant={statusVariant(s.status)}>
                      {t(`status.${s.status}`)}
                      {s.status === 'expired' && (
                        <Clock className="w-3 h-3 ml-1" />
                      )}
                    </Badge>
                  </td>
                  <td className="px-4 py-3 text-sm text-slate-600 hidden lg:table-cell">
                    {s.currentDownloads}
                    {s.maxDownloads > 0 ? ` / ${s.maxDownloads}` : ''}
                  </td>
                  <td className="px-4 py-3 text-sm text-slate-500 hidden lg:table-cell">
                    {formatDate(s.expireAt)}
                  </td>
                  <td className="px-4 py-3 text-sm text-slate-400 hidden xl:table-cell">
                    {formatRelativeTime(s.createdAt)}
                  </td>
                  <td className="px-2 py-3">
                    {s.status === 'active' && (
                      <Button
                        variant="ghost"
                        size="icon"
                        className="h-8 w-8 text-slate-400 hover:text-destructive"
                        onClick={() => setRevokeTarget(s)}
                      >
                        <Ban className="w-4 h-4" />
                      </Button>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <Pagination
            pageNum={pageResult?.pageNum ?? 1}
            totalPages={pageResult?.totalPages ?? 1}
            onPageChange={handlePageChange}
          />
        </div>
      )}

      <Dialog open={!!revokeTarget} onOpenChange={() => setRevokeTarget(null)}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>{t('pages:shares.revokeDialogTitle')}</DialogTitle>
            <DialogDescription>
              {t('pages:shares.revokeDialogDesc')}
            </DialogDescription>
          </DialogHeader>
          {revokeTarget && (
            <div className="text-sm space-y-1">
              <p>
                {t('pages:shares.tokenLabel')}{' '}
                <span className="font-mono">{revokeTarget.token.substring(0, 20)}...</span>
              </p>
              <p>
                {t('pages:shares.filesLabel')}{' '}
                {revokeTarget.objectKeys?.length ?? 0} file(s)
              </p>
            </div>
          )}
          <DialogFooter>
            <Button variant="outline" onClick={() => setRevokeTarget(null)}>
              {t('button.cancel')}
            </Button>
            <Button
              variant="destructive"
              onClick={() => {
                if (revokeTarget) revokeMutation.mutate(revokeTarget.id)
              }}
              disabled={revokeMutation.isPending}
            >
              {revokeMutation.isPending ? t('status.revoking') : t('button.revoke')}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
