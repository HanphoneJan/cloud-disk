import { create } from 'zustand'
import i18next from '@/i18n'

type Locale = 'zh-CN' | 'en'

interface LocaleState {
  locale: Locale
  setLocale: (locale: Locale) => void
  toggle: () => void
}

const initialLocale: Locale =
  (localStorage.getItem('i18nextLng') as Locale) === 'en' ? 'en' : 'zh-CN'

export const useLocaleStore = create<LocaleState>((set, get) => ({
  locale: initialLocale,

  setLocale: (locale: Locale) => {
    i18next.changeLanguage(locale)
    localStorage.setItem('i18nextLng', locale)
    set({ locale })
  },

  toggle: () => {
    const next = get().locale === 'zh-CN' ? 'en' : 'zh-CN'
    get().setLocale(next)
  },
}))
