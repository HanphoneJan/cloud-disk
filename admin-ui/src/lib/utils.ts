import { type ClassValue, clsx } from 'clsx'
import { twMerge } from 'tailwind-merge'
import i18next from '@/i18n'

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs))
}

const unitMap: Record<string, string> = {
  B: 'unit.bytes',
  KB: 'unit.kb',
  MB: 'unit.mb',
  GB: 'unit.gb',
  TB: 'unit.tb',
}

export function formatBytes(bytes: number): string {
  if (bytes === 0) return `0 ${i18next.t('unit.bytes', 'B')}`
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + i18next.t(unitMap[sizes[i]], sizes[i])
}

export function formatDate(date: string | number | undefined): string {
  if (!date) return '-'
  const locale = i18next.language === 'zh-CN' ? 'zh-CN' : 'en-US'
  return new Date(date).toLocaleString(locale)
}

export function formatRelativeTime(date: string | number | undefined): string {
  if (!date) return '-'
  const t = i18next.t.bind(i18next)
  const now = Date.now()
  const then = new Date(date).getTime()
  const diff = now - then
  const minutes = Math.floor(diff / 60000)
  if (minutes < 1) return t('time.justNow', 'just now')
  if (minutes < 60) return t('time.minutesAgo', '{{count}}m ago', { count: minutes })
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return t('time.hoursAgo', '{{count}}h ago', { count: hours })
  const days = Math.floor(hours / 24)
  if (days < 30) return t('time.daysAgo', '{{count}}d ago', { count: days })
  return formatDate(date)
}
