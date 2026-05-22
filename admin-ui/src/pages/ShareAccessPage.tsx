import { useState } from 'react'
import { useParams } from '@tanstack/react-router'
import { useQuery } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { getShareFiles, downloadShareFile } from '@/api/shares'
import { Button } from '@/components/ui/button'
import { Input } from '@/components/ui/input'
import { formatBytes } from '@/lib/utils'
import {
  File,
  Download,
  Lock,
  Share2,
  Loader2,
  AlertCircle,
  HardDrive,
} from 'lucide-react'

export default function ShareAccessPage() {
  const params = useParams({ strict: false }) as { token?: string }
  const token = params.token ?? ''
  const { t } = useTranslation()

  const [password, setPassword] = useState('')
  const [submittedPassword, setSubmittedPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [downloading, setDownloading] = useState<string | null>(null)

  const {
    data: files,
    isLoading,
    isError,
  } = useQuery({
    queryKey: ['share-files', token, submittedPassword],
    queryFn: () => getShareFiles(token),
    enabled: !!token,
    retry: false,
  })

  const handlePasswordSubmit = () => {
    setSubmittedPassword(password)
    setError(null)
  }

  const handleDownload = async (objectKey: string) => {
    if (!token) return
    setDownloading(objectKey)
    try {
      const blob = await downloadShareFile(token, objectKey, submittedPassword || undefined)
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = objectKey.split('/').pop() ?? objectKey
      document.body.appendChild(a)
      a.click()
      document.body.removeChild(a)
      URL.revokeObjectURL(url)
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : t('error.downloadFailed')
      setError(msg)
    } finally {
      setDownloading(null)
    }
  }

  return (
    <div className="min-h-screen bg-slate-50 flex items-center justify-center p-4">
      <div className="w-full max-w-2xl">
        <div className="text-center mb-8">
          <div className="w-16 h-16 bg-primary/10 rounded-2xl flex items-center justify-center mx-auto mb-4">
            <Share2 className="w-8 h-8 text-primary" />
          </div>
          <h1 className="text-2xl font-bold">{t('pages:shareAccess.title')}</h1>
          <p className="text-sm text-slate-500 mt-1">
            {t('pages:shareAccess.subtitle')}
          </p>
        </div>

        <div className="rounded-xl border border-slate-200 bg-white shadow-sm">
          {isLoading ? (
            <div className="flex items-center justify-center py-16 text-slate-400">
              <Loader2 className="w-6 h-6 animate-spin mr-2" />
              {t('status.loading')}
            </div>
          ) : isError ? (
            <div className="p-8">
              <div className="flex flex-col items-center justify-center py-8 text-slate-400">
                <Lock className="w-12 h-12 mb-3 text-amber-500" />
                <p className="text-sm font-medium text-slate-700">
                  {submittedPassword
                    ? t('error.incorrectPassword')
                    : t('pages:shareAccess.passwordProtected')}
                </p>
                <p className="text-xs text-slate-400 mt-1 mb-4">
                  {t('pages:shareAccess.passwordHint')}
                </p>
                <div className="flex items-center gap-2 w-full max-w-xs">
                  <Input
                    type="password"
                    placeholder={t('pages:shareAccess.passwordPlaceholder')}
                    value={password}
                    onChange={(e) => {
                      setPassword(e.target.value)
                      setError(null)
                    }}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') handlePasswordSubmit()
                    }}
                  />
                  <Button onClick={handlePasswordSubmit}>{t('button.unlock')}</Button>
                </div>
                {error && (
                  <p className="text-sm text-destructive mt-3">{error}</p>
                )}
              </div>
            </div>
          ) : !files || files.length === 0 ? (
            <div className="flex flex-col items-center justify-center py-16 text-slate-400">
              <HardDrive className="w-12 h-12 mb-3 text-slate-300" />
              <p className="text-sm">{t('empty.noShareFiles')}</p>
            </div>
          ) : (
            <div>
              {error && (
                <div className="m-4 flex items-center gap-2 p-3 rounded-lg bg-destructive/10 text-destructive text-sm">
                  <AlertCircle className="h-4 w-4 shrink-0" />
                  <span>{error}</span>
                  <Button
                    variant="ghost"
                    size="icon"
                    className="ml-auto h-6 w-6"
                    onClick={() => setError(null)}
                  >
                    x
                  </Button>
                </div>
              )}

              <table className="w-full">
                <thead>
                  <tr className="border-b border-slate-200 bg-slate-50">
                    <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 rounded-tl-xl">
                      {t('table.name')}
                    </th>
                    <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden sm:table-cell">
                      {t('table.size')}
                    </th>
                    <th className="text-left text-xs font-medium text-slate-500 px-4 py-2.5 hidden md:table-cell">
                      {t('table.type')}
                    </th>
                    <th className="text-right text-xs font-medium text-slate-500 px-4 py-2.5 rounded-tr-xl">
                      {t('button.download')}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {files.map((file, idx) => (
                    <tr
                      key={file.objectKey ?? idx}
                      className="border-b border-slate-100 last:border-b-0 hover:bg-slate-50 transition-colors"
                    >
                      <td className="px-4 py-3">
                        <div className="flex items-center gap-2 text-sm">
                          <File className="w-4 h-4 text-blue-500 shrink-0" />
                          <span className="truncate max-w-[300px] text-slate-700">
                            {file.objectKey.split('/').pop()}
                          </span>
                        </div>
                      </td>
                      <td className="px-4 py-3 text-sm text-slate-600 hidden sm:table-cell">
                        {formatBytes(file.size)}
                      </td>
                      <td className="px-4 py-3 text-sm text-slate-400 hidden md:table-cell max-w-[150px] truncate">
                        {file.contentType || '-'}
                      </td>
                      <td className="px-4 py-3 text-right">
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => handleDownload(file.objectKey)}
                          disabled={downloading === file.objectKey}
                        >
                          {downloading === file.objectKey ? (
                            <Loader2 className="w-4 h-4 animate-spin" />
                          ) : (
                            <Download className="w-4 h-4" />
                          )}
                          <span className="ml-1">{t('button.download')}</span>
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>

        <p className="text-center text-xs text-slate-400 mt-6">
          {t('pages:shareAccess.poweredBy')}
        </p>
      </div>
    </div>
  )
}
