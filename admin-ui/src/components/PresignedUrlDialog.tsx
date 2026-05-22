import { useState, useEffect } from 'react'
import { useTranslation } from 'react-i18next'
import { generatePresignedUrl } from '@/api/objects'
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
import { Copy, Check, Loader2 } from 'lucide-react'

interface PresignedUrlDialogProps {
  bucketName: string
  objectKey: string
  open: boolean
  onClose: () => void
}

export default function PresignedUrlDialog({
  bucketName,
  objectKey,
  open,
  onClose,
}: PresignedUrlDialogProps) {
  const { t } = useTranslation()
  const [url, setUrl] = useState('')
  const [method, setMethod] = useState('GET')
  const [expiresIn, setExpiresIn] = useState(3600)
  const [loading, setLoading] = useState(false)
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState('')

  useEffect(() => {
    if (open && bucketName && objectKey) {
      setLoading(true)
      setError('')
      generatePresignedUrl(bucketName, objectKey)
        .then((res) => {
          setUrl(res.url)
          setMethod(res.method)
          setExpiresIn(res.expiresIn)
        })
        .catch((err: unknown) => {
          setError(err instanceof Error ? err.message : t('error.failedToLoad'))
        })
        .finally(() => {
          setLoading(false)
        })
    }
  }, [open, bucketName, objectKey, t])

  const handleCopy = async () => {
    try {
      await navigator.clipboard.writeText(url)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      setError(t('pages:presignedUrl.copyFailed'))
    }
  }

  const handleClose = () => {
    setUrl('')
    setMethod('GET')
    setExpiresIn(3600)
    setCopied(false)
    setError('')
    onClose()
  }

  const fileName = objectKey.split('/').pop() || objectKey

  return (
    <Dialog open={open} onOpenChange={handleClose}>
      <DialogContent className="max-w-lg">
        <DialogHeader>
          <DialogTitle>{t('pages:presignedUrl.title')}</DialogTitle>
          <DialogDescription>
            {t('pages:presignedUrl.desc')}
          </DialogDescription>
        </DialogHeader>

        {loading ? (
          <div className="flex items-center justify-center py-8">
            <Loader2 className="w-6 h-6 animate-spin text-slate-400" />
          </div>
        ) : error ? (
          <div className="text-destructive text-sm py-4">{error}</div>
        ) : (
          <div className="space-y-4">
            <div>
              <Label className="text-sm text-slate-600">{t('table.name')}</Label>
              <div className="text-sm font-medium truncate">{fileName}</div>
            </div>

            <div className="grid grid-cols-2 gap-4">
              <div>
                <Label className="text-sm text-slate-600">{t('pages:presignedUrl.method')}</Label>
                <div className="text-sm font-medium">{method}</div>
              </div>
              <div>
                <Label className="text-sm text-slate-600">{t('pages:presignedUrl.expiresIn')}</Label>
                <div className="text-sm font-medium">
                  {expiresIn} {t('pages:presignedUrl.seconds')}
                </div>
              </div>
            </div>

            <div className="space-y-2">
              <Label className="text-sm text-slate-600">URL</Label>
              <div className="flex items-center gap-2">
                <Input
                  value={url}
                  readOnly
                  className="font-mono text-xs"
                />
                <Button
                  variant="outline"
                  size="icon"
                  onClick={handleCopy}
                  className="shrink-0"
                >
                  {copied ? (
                    <Check className="w-4 h-4 text-green-500" />
                  ) : (
                    <Copy className="w-4 h-4" />
                  )}
                </Button>
              </div>
              {copied && (
                <p className="text-xs text-green-600">{t('pages:presignedUrl.copySuccess')}</p>
              )}
            </div>
          </div>
        )}

        <DialogFooter>
          <Button variant="outline" onClick={handleClose}>
            {t('button.close')}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
