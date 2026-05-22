import { Link, Outlet, useLocation } from '@tanstack/react-router'
import { useAuthStore } from '@/stores/auth'
import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/button'
import LocaleSwitcher from '@/components/LocaleSwitcher'
import {
  FolderOpen,
  HardDrive,
  Share2,
  Trash2,
  LogOut,
} from 'lucide-react'
import { cn, formatBytes } from '@/lib/utils'

export default function AppLayout() {
  const { user, logout } = useAuthStore()
  const location = useLocation()
  const { t } = useTranslation()

  const navItems = [
    { to: '/', label: t('nav.myFiles'), icon: FolderOpen },
    { to: '/shares', label: t('nav.shares'), icon: Share2 },
    { to: '/recycle', label: t('nav.recycleBin'), icon: Trash2 },
  ]

  const totalSpace = user?.totalSpace ?? 0
  const usedSpace = user?.usedSpace ?? 0
  const usagePercent = totalSpace > 0 ? (usedSpace / totalSpace) * 100 : 0

  return (
    <div className="flex h-screen bg-slate-50">
      {/* Sidebar */}
      <aside className="w-64 bg-white border-r border-slate-200 flex flex-col shrink-0">
        {/* Logo */}
        <div className="p-4 border-b border-slate-200">
          <Link to="/" className="flex items-center gap-2">
            <div className="w-8 h-8 bg-primary/10 rounded-lg flex items-center justify-center">
              <HardDrive className="w-5 h-5 text-primary" />
            </div>
            <span className="font-bold text-lg">{t('pages:login.title')}</span>
          </Link>
        </div>

        {/* Nav */}
        <nav className="flex-1 p-3 space-y-1">
          {navItems.map((item) => {
            const isActive =
                item.to === '/'
                  ? location.pathname === '/' || location.pathname.startsWith('/browse/')
                  : location.pathname === item.to
            return (
              <Link
                key={item.to}
                to={item.to}
                className={cn(
                  'flex items-center gap-3 px-3 py-2.5 rounded-lg text-sm font-medium transition-colors',
                  isActive
                    ? 'bg-primary/10 text-primary'
                    : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
                )}
              >
                <item.icon className="w-4 h-4" />
                {item.label}
              </Link>
            )
          })}
        </nav>

        {/* User info & storage */}
        <div className="p-4 border-t border-slate-200 space-y-3">
          {/* Storage bar */}
          <div className="space-y-1.5">
            <div className="flex justify-between text-xs text-slate-500">
              <span>{t('storage.label')}</span>
              <span>
                {formatBytes(usedSpace)} / {formatBytes(totalSpace)}
              </span>
            </div>
            <div className="w-full bg-slate-200 rounded-full h-1.5">
              <div
                className="bg-primary h-1.5 rounded-full transition-all"
                style={{ width: `${Math.min(100, usagePercent)}%` }}
              />
            </div>
          </div>

          {/* User */}
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2 min-w-0">
              <div className="w-8 h-8 rounded-full bg-primary/10 flex items-center justify-center shrink-0">
                <span className="text-sm font-medium text-primary">
                  {user?.username?.charAt(0)?.toUpperCase() ?? 'U'}
                </span>
              </div>
              <span className="text-sm font-medium truncate text-slate-700">
                {user?.username ?? 'User'}
              </span>
            </div>
            <div className="flex items-center gap-2">
              <LocaleSwitcher />
              <Button
                variant="ghost"
                size="icon"
                onClick={logout}
                title={t('button.logout')}
              >
                <LogOut className="w-4 h-4" />
              </Button>
            </div>
          </div>
        </div>
      </aside>

      {/* Main content */}
      <main className="flex-1 overflow-auto">
        <div className="p-6">
          <Outlet />
        </div>
      </main>
    </div>
  )
}
