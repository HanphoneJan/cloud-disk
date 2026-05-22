import { useState, useEffect } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { copyObject } from '@/api/objects'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Label } from '@/components/ui/label'
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog'
import { Loader2, Copy, Check } from 'lucide-react'

interface CopyObjectDialogProps {
  bucketName: string
  objectKey: string
  open: boolean
  onClose: () => void
  onSuccess?: () => void
}

export default function CopyObjectDialog({
  bucketName,
  objectKey,
  open,
  onClose,
  onSuccess,
}: CopyObjectDialogProps) {
  const { t } = useTranslation()
  const [destKey, setDestKey] = useState('')
  const [error, setError] = useState('')

  // Generate default destination path
  useEffect(() => {
    if (open && objectKey) {
      const parts = objectKey.split('/')
      const fileName = parts[parts.length - 1]
      const nameParts = fileName.split('.')
      let newFileName = fileName
      if (nameParts.length > 1) {
        const ext = nameParts.pop()
        const name = nameParts.join('.')
        newFileName = `${name}-copy.${ext}`
      } else {
        newFileName = `${fileName}-copy`
      }
      parts[parts.length - 1] = newFileName
      setDestKey(parts.join('/'))
      setError('')
    }
  }, [open, objectKey])

  const mutation = useMutation({
    mutationFn: () => copyObject(bucketName, objectKey, bucketName, destKey),
    onSuccess: () => {
      onSuccess?.()
      handleClose()
    },
    onError: (err: unknown) => {
      setError(err instanceof Error ? err.message : t('pages:copyObject.copyFailed'))
    },
  })

  const handleClose = () => {
    setDestKey('')
    setError('')
    mutation.reset()
    onClose()
  }

  const fileName = objectKey.split('/').pop() || objectKey

  return (
    <Dialog open={open} onOpenChange={handleClose}>
      <DialogContent className="max-w-md">
        <DialogHeader>
          <DialogTitle>{t('pages:copyObject.title')}</DialogTitle>
          <DialogDescription>
            {t('pages:copyObject.desc')}
          </DialogDescription>
        </DialogHeader>

        <div className="space-y-4">
          <div>
            <Label className="text-sm text-slate-600">{t('table.name')}</Label>
            <div className="text-sm font-medium truncate">{fileName}</div>
          </div>

          <div className="space-y-2">
            <Label className="text-sm">{t('pages:copyObject.destPlaceholder')}</Label>
            <Input
              value={destKey}
              onChange={(e) => setDestKey(e.target.value)}
              placeholder={t('pages:copyObject.destPlaceholder')}
              autoFocus
            />
          </div>

          {error && (
            <div className="text-destructive text-sm">{error}</div>
          )}
        </div>

        <DialogFooter>
          <Button variant="outline" onClick={handleClose}>
            {t('button.cancel')}
          </Button>
          <Button
            onClick={() => mutation.mutate()}
            disabled={mutation.isPending || !destKey.trim() || destKey === objectKey}
          >
            {mutation.isPending ? (
              <>
                <Loader2 className="w-4 h-4 mr-2 animate-spin" />
                {t('status.creating')}
              </>
            ) : (
              <>
                <Copy className="w-4 h-4 mr-2" />
                {t('button.copy')}
              </>
            )}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
