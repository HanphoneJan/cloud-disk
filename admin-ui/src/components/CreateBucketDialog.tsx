import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { createBucket } from '@/api/buckets'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from '@/components/ui/select'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle, DialogDescription } from '@/components/ui/dialog'
import { useAuthStore } from '@/stores/auth'

const STORAGE_TYPES = [
  { value: 'MINIO', label: 'MinIO' },
  { value: 'LOCAL', labelKey: 'pages:buckets.storageLocal' },
  { value: 'OSS', labelKey: 'pages:buckets.storageOss' },
] as const

interface CreateBucketDialogProps {
  open: boolean
  onOpenChange: (open: boolean) => void
  onCreated?: () => void
}

export default function CreateBucketDialog({ open, onOpenChange, onCreated }: CreateBucketDialogProps) {
  const user = useAuthStore((s) => s.user)
  const userId = user?.id ?? ''
  const { t } = useTranslation()

  const [newBucketName, setNewBucketName] = useState('')
  const [storageType, setStorageType] = useState('MINIO')

  const createMutation = useMutation({
    mutationFn: ({ name, type }: { name: string; type: string }) => createBucket(name, userId, type),
    onSuccess: () => {
      setNewBucketName('')
      setStorageType('MINIO')
      onCreated?.()
    },
  })

  const handleCreate = () => {
    if (!newBucketName.trim()) return
    createMutation.mutate({ name: newBucketName.trim(), type: storageType })
  }

  const handleOpenChange = (open: boolean) => {
    if (!open) setStorageType('MINIO')
    onOpenChange(open)
  }

  return (
    <Dialog open={open} onOpenChange={handleOpenChange}>
      <DialogContent hideOverlay>
        <DialogHeader>
          <DialogTitle>{t('pages:buckets.createDialogTitle')}</DialogTitle>
          <DialogDescription>{t('pages:buckets.createDialogDesc')}</DialogDescription>
        </DialogHeader>
        <div className="space-y-4">
          <div className="space-y-2">
            <Input
              placeholder={t('pages:buckets.createPlaceholder')}
              value={newBucketName}
              onChange={(e) => setNewBucketName(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && newBucketName.trim()) {
                  handleCreate()
                }
              }}
              autoFocus
            />
            <p className="text-xs text-slate-400 leading-relaxed">
              {t('pages:buckets.namingRule')}
            </p>
          </div>
          <div className="space-y-2">
            <Label>{t('pages:buckets.storageType')}</Label>
            <Select value={storageType} onValueChange={setStorageType}>
              <SelectTrigger>
                <SelectValue />
              </SelectTrigger>
              <SelectContent portal>
                {STORAGE_TYPES.map((st) => (
                  <SelectItem key={st.value} value={st.value}>
                    {'labelKey' in st ? t(st.labelKey) : st.label}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
        </div>
        <DialogFooter>
          <Button variant="outline" onClick={() => onOpenChange(false)}>
            {t('button.cancel')}
          </Button>
          <Button onClick={handleCreate} disabled={!newBucketName.trim() || createMutation.isPending}>
            {createMutation.isPending ? t('status.creating') : t('button.create')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
