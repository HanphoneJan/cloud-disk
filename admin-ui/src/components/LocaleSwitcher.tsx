import { useLocaleStore } from '@/stores/locale'
import { cn } from '@/lib/utils'

export default function LocaleSwitcher() {
  const { locale, setLocale } = useLocaleStore()

  return (
    <div className="inline-flex items-center rounded-full bg-slate-100 p-0.5 text-xs font-medium">
      <button
        onClick={() => setLocale('zh-CN')}
        className={cn(
          'px-2.5 py-1 rounded-full transition-all',
          locale === 'zh-CN'
            ? 'bg-white text-slate-900 shadow-sm'
            : 'text-slate-500 hover:text-slate-700'
        )}
      >
        中
      </button>
      <button
        onClick={() => setLocale('en')}
        className={cn(
          'px-2.5 py-1 rounded-full transition-all',
          locale === 'en'
            ? 'bg-white text-slate-900 shadow-sm'
            : 'text-slate-500 hover:text-slate-700'
        )}
      >
        EN
      </button>
    </div>
  )
}
