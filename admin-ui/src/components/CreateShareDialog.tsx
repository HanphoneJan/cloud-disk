import { useState } from 'react'
import { useMutation } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { createShare } from '@/api/shares'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { Checkbox } from '@/components/ui/checkbox'
import { Label } from '@/components/ui/label'
import { Dialog, DialogContent, DialogFooter, DialogHeader, DialogTitle, DialogDescription } from '@/components/ui/dialog'
import { Copy, Check } from 'lucide-react'

interface CreateShareDialogProps {
  bucketName: string
  objectKeys: string[]
  open: boolean
  onClose: () => void
  onCreated?: (token: string) => void
}

export default function CreateShareDialog({
  bucketName,
  objectKeys,
  open,
  onClose,
  onCreated,
}: CreateShareDialogProps) {
  const { t } = useTranslation()
  const [password, setPassword] = useState('')
  const [expireMinutes, setExpireMinutes] = useState('1440')
  const [maxDownloads, setMaxDownloads] = useState('0')
  const [hasPassword, setHasPassword] = useState(false)
  const [hasMaxDownloads, setHasMaxDownloads] = useState(false)
  const [shareToken, setShareToken] = useState('')
  const [copied, setCopied] = useState(false)

  const mutation = useMutation({
    mutationFn: () =>
      createShare({
        bucketName,
        objectKeys,
        password: hasPassword ? password || undefined : undefined,
        expireMinutes: parseInt(expireMinutes) || 1440,
        maxDownloads: hasMaxDownloads ? parseInt(maxDownloads) || 0 : 0,
      }),
    onSuccess: (data: { token: string }) => {
      setShareToken(data.token)
      onCreated?.(data.token)
    },
  })

  const handleCopy = async () => {
    const url = `${window.location.origin}/s/${shareToken}`
    await navigator.clipboard.writeText(url)
    setCopied(true)
    setTimeout(() => setCopied(false), 2000)
  }

  const handleClose = () => {
    setShareToken('')
    setCopied(false)
    setPassword('')
    setHasPassword(false)
    setHasMaxDownloads(false)
    setExpireMinutes('1440')
    setMaxDownloads('0')
    onClose()
  }

  const fileCount = objectKeys.length
  const createDesc = t('pages:createShare.createDescFile')

  return (
    <Dialog open={open} onOpenChange={handleClose}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>
            {shareToken ? t('pages:createShare.successTitle') : t('pages:createShare.createTitle')}
          </DialogTitle>
          <DialogDescription>
            {shareToken
              ? t('pages:createShare.successDesc')
              : `${createDesc.replace('file(s)', String(fileCount))} ${bucketName}`}
          </DialogDescription>
        </DialogHeader>

        {shareToken ? (
          <div className="space-y-3">
            <div className="flex items-center gap-2">
              <Input
                value={`${window.location.origin}/s/${shareToken}`}
                readOnly
                className="font-mono text-sm"
              />
              <Button variant="outline" size="icon" onClick={handleCopy} className="shrink-0">
                {copied ? <Check className="w-4 h-4 text-green-500" /> : <Copy className="w-4 h-4" />}
              </Button>
            </div>
          </div>
        ) : (
          <div className="space-y-4">
            <div>
              <p className="text-sm text-slate-600 mb-2">
                {t('pages:createShare.filesLabel')}{' '}
                {objectKeys.map(k => k.split('/').pop()).join(', ')}
              </p>
            </div>

            <div className="flex items-center gap-2">
              <Checkbox
                id="has-password"
                checked={hasPassword}
                onCheckedChange={(v: boolean) => setHasPassword(v === true)}
              />
              <Label htmlFor="has-password" className="text-sm">
                {t('pages:createShare.passwordProtection')}
              </Label>
            </div>
            {hasPassword && (
              <Input
                type="password"
                placeholder={t('pages:createShare.passwordPlaceholder')}
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            )}

            <div className="space-y-1">
              <Label className="text-sm">{t('pages:createShare.expireMinutes')}</Label>
              <Input
                type="number"
                value={expireMinutes}
                onChange={(e) => setExpireMinutes(e.target.value)}
              />
            </div>

            <div className="flex items-center gap-2">
              <Checkbox
                id="has-max"
                checked={hasMaxDownloads}
                onCheckedChange={(v: boolean) => setHasMaxDownloads(v === true)}
              />
              <Label htmlFor="has-max" className="text-sm">
                {t('pages:createShare.limitDownloads')}
              </Label>
            </div>
            {hasMaxDownloads && (
              <Input
                type="number"
                placeholder={t('pages:createShare.maxDownloadsPlaceholder')}
                value={maxDownloads}
                onChange={(e) => setMaxDownloads(e.target.value)}
              />
            )}
          </div>
        )}

        <DialogFooter>
          <Button variant="outline" onClick={handleClose}>
            {shareToken ? t('button.close') : t('button.cancel')}
          </Button>
          {!shareToken && (
            <Button
              onClick={() => mutation.mutate()}
              disabled={mutation.isPending}
            >
              {mutation.isPending ? t('status.creating') : t('button.create')}
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}
