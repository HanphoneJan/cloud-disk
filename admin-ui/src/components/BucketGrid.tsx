import { useTranslation } from 'react-i18next'
import type { Bucket } from '@/types/api'
import BucketCard from '@/components/BucketCard'
import { Plus } from 'lucide-react'

interface BucketGridProps {
  buckets: Bucket[]
  onDelete: (bucketName: string) => void
  onCreateClick: () => void
}

export default function BucketGrid({ buckets, onDelete, onCreateClick }: BucketGridProps) {
  const { t } = useTranslation()

  return (
    <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-4">
      {buckets.map((b) => (
        <BucketCard key={b.Name} bucket={b} onDelete={onDelete} />
      ))}
      <div
        className="p-4 rounded-lg border-2 border-dashed border-slate-300 bg-white hover:border-primary/50 hover:bg-slate-50 transition-colors cursor-pointer flex flex-col items-center justify-center min-h-[120px]"
        onClick={onCreateClick}
      >
        <Plus className="w-8 h-8 text-slate-400 mb-2" />
        <span className="text-sm text-slate-500">{t('button.createBucket')}</span>
      </div>
    </div>
  )
}
