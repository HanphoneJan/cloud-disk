import { useMutation } from '@tanstack/react-query'
import { toast } from 'sonner'
import { useTranslation } from 'react-i18next'
import { deleteBucket } from '@/api/buckets'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle, DialogDescription } from '@/components/ui/dialog'

interface DeleteBucketDialogProps {
  bucketName: string | null
  onClose: () => void
  onDeleted?: () => void
}

export default function DeleteBucketDialog({ bucketName, onClose, onDeleted }: DeleteBucketDialogProps) {
  const { t } = useTranslation()

  const deleteMutation = useMutation({
    mutationFn: (name: string) => deleteBucket(name),
    onSuccess: () => {
      onDeleted?.()
      onClose()
    },
    onError: (err: Error) => {
      toast.error(err.message || t('error.deleteFailed'))
    },
  })

  return (
    <Dialog open={!!bucketName} onOpenChange={() => onClose()}>
      <DialogContent hideOverlay>
        <DialogHeader>
          <DialogTitle>{t('pages:buckets.deleteDialogTitle')}</DialogTitle>
          <DialogDescription>
            {t('pages:buckets.deleteDialogDesc')}{' '}
            <span className="font-medium text-foreground">{bucketName}</span>?
            {' '}{t('pages:buckets.deleteDialogNote')}
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" onClick={onClose}>
            {t('button.cancel')}
          </Button>
          <Button
            variant="destructive"
            onClick={() => bucketName && deleteMutation.mutate(bucketName)}
            disabled={deleteMutation.isPending}
          >
            {deleteMutation.isPending ? t('status.deleting') : t('button.delete')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
