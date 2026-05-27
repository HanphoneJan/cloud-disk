import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { listBuckets } from '@/api/buckets'
import { Button } from '@/components/ui/button'
import Pagination from '@/components/Pagination'
import BucketGrid from '@/components/BucketGrid'
import CreateBucketDialog from '@/components/CreateBucketDialog'
import DeleteBucketDialog from '@/components/DeleteBucketDialog'
import { HardDrive, Plus, Loader2, AlertCircle } from 'lucide-react'

export default function MyFilesPage() {
  const queryClient = useQueryClient()
  const { t } = useTranslation()
  const [pageNum, setPageNum] = useState(1)

  const { data: pageResult, isLoading, isError, refetch } = useQuery({
    queryKey: ['buckets', pageNum],
    queryFn: () => listBuckets(pageNum, 20),
  })

  const buckets = pageResult?.list ?? []

  const [showCreate, setShowCreate] = useState(false)
  const [deleteTarget, setDeleteTarget] = useState<string | null>(null)

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <h1 className="text-xl font-bold">{t('pages:myFiles.title')}</h1>
        <Button size="sm" onClick={() => setShowCreate(true)}>
          <Plus className="w-4 h-4" />
          {t('button.createBucket')}
        </Button>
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
      ) : !buckets || buckets.length === 0 ? (
        <div className="flex flex-col items-center justify-center py-16 text-slate-400">
          <HardDrive className="w-12 h-12 mb-3 text-slate-300" />
          <p className="text-sm font-medium">{t('empty.noBuckets')}</p>
          <p className="text-xs mt-1">{t('empty.noBucketsHint')}</p>
          <Button variant="outline" size="sm" className="mt-3" onClick={() => setShowCreate(true)}>
            {t('button.createBucket')}
          </Button>
        </div>
      ) : (
        <>
          <BucketGrid
            buckets={buckets}
            onDelete={setDeleteTarget}
            onCreateClick={() => setShowCreate(true)}
          />
          <Pagination
            pageNum={pageResult?.pageNum ?? 1}
            totalPages={pageResult?.totalPages ?? 1}
            onPageChange={setPageNum}
          />
        </>
      )}

      <CreateBucketDialog
        open={showCreate}
        onOpenChange={setShowCreate}
        onCreated={() => queryClient.invalidateQueries({ queryKey: ['buckets'] })}
      />
      <DeleteBucketDialog
        bucketName={deleteTarget}
        onClose={() => setDeleteTarget(null)}
        onDeleted={() => queryClient.invalidateQueries({ queryKey: ['buckets'] })}
      />
    </div>
  )
}
