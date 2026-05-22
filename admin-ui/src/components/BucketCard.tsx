import { Link } from '@tanstack/react-router'
import { useTranslation } from 'react-i18next'
import type { Bucket } from '@/types/api'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { HardDrive, MoreHorizontal, Trash2 } from 'lucide-react'
import { formatRelativeTime, formatBytes } from '@/lib/utils'

interface BucketCardProps {
  bucket: Bucket
  onDelete: (bucketName: string) => void
}

export default function BucketCard({ bucket, onDelete }: BucketCardProps) {
  const { t } = useTranslation()
  const objectCount = parseInt(bucket.ObjectCount) || 0
  const totalSize = parseInt(bucket.TotalSize) || 0

  return (
    <Link
      to="/browse/$bucket"
      params={{ bucket: bucket.Name }}
      className="block p-4 rounded-lg border border-slate-200 bg-white hover:border-primary/50 hover:shadow-sm transition-all group"
    >
      <div className="flex items-start justify-between">
        <div className="flex items-center gap-3 min-w-0 flex-1">
          <div className="w-10 h-10 bg-primary/10 rounded-lg flex items-center justify-center shrink-0 group-hover:bg-primary/20 transition-colors">
            <HardDrive className="w-5 h-5 text-primary" />
          </div>
          <div className="min-w-0">
            <p className="font-medium text-sm truncate">{bucket.Name}</p>
            <p className="text-xs text-slate-400">
              {formatRelativeTime(bucket.CreationDate)}
            </p>
          </div>
        </div>
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <Button
              variant="ghost"
              size="icon"
              className="h-8 w-8 text-slate-400 hover:text-slate-600 shrink-0"
              onClick={(e) => e.preventDefault()}
            >
              <MoreHorizontal className="w-4 h-4" />
            </Button>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" onClick={(e) => e.preventDefault()}>
            <DropdownMenuItem
              className="text-destructive focus:text-destructive"
              onClick={(e) => {
                e.preventDefault()
                onDelete(bucket.Name)
              }}
            >
              <Trash2 className="w-4 h-4" />
              {t('contextMenu.delete')}
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenu>
      </div>
      <div className="mt-3 flex items-center gap-3 text-xs text-slate-400">
        <span>{objectCount} {t('table.files')}</span>
        {totalSize > 0 && (
          <span>· {formatBytes(totalSize)}</span>
        )}
      </div>
    </Link>
  )
}
