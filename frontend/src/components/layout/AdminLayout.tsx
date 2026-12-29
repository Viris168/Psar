import { Link, NavLink, Outlet } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { LanguageSwitcher } from '@/components/LanguageSwitcher'
import { AccountMenu } from '@/components/layout/AccountMenu'
import { cn } from '@/components/ui/cn'
import { DASHBOARD_ROLES, useAuthState } from '@/lib/auth'
import type { Role } from '@/types/api'

interface NavItem {
  to: string
  label: string
  roles: Role[]
}

/** Admin pages visible per role. The backend checks every action again. Later admin phases add items here. */
const NAV: NavItem[] = [
  { to: '/admin/dashboard', label: 'dashboard.title', roles: DASHBOARD_ROLES },
  { to: '/admin/purchase-approvals', label: 'approvals.title', roles: DASHBOARD_ROLES },
  { to: '/admin/chat', label: 'assistant.title', roles: ['ADMIN', 'MANAGER', 'STAFF'] },
  { to: '/admin/ai-metrics', label: 'aiMetrics.title', roles: ['ADMIN'] },
  { to: '/admin/documents', label: 'assistant.docs', roles: ['ADMIN'] },
  { to: '/admin/orders', label: 'admin.nav.orders', roles: ['ADMIN', 'MANAGER', 'STAFF'] },
]

export function AdminLayout() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  const items = NAV.filter((item) => user && item.roles.includes(user.role))
  const link = ({ isActive }: { isActive: boolean }) =>
    cn('whitespace-nowrap rounded-lg px-3 py-2 text-sm', isActive ? 'bg-emerald-50 font-medium text-emerald-800' : 'text-gray-700 hover:bg-gray-100')

  return (
    <div className="flex min-h-screen flex-col md:flex-row">
      <aside className="border-b border-gray-200 bg-white md:w-56 md:shrink-0 md:border-b-0 md:border-r">
        <div className="flex items-center justify-between px-4 py-3 md:block">
          <Link to="/admin/orders" className="text-lg font-bold text-emerald-700">
            {t('app.name')} <span className="text-sm font-medium text-gray-500">· {t('nav.admin')}</span>
          </Link>
          <div className="flex items-center gap-1 md:hidden">
            <AccountMenu />
            <LanguageSwitcher />
          </div>
        </div>
        <nav aria-label={t('nav.admin')} className="flex gap-1 overflow-x-auto px-3 pb-2 md:flex-col md:pb-4">
          {items.map((item) => (
            <NavLink key={item.to} to={item.to} className={link}>
              {t(item.label)}
            </NavLink>
          ))}
          <Link to="/" className="whitespace-nowrap rounded-lg px-3 py-2 text-sm text-gray-500 hover:bg-gray-100">
            {t('admin.nav.storefront')}
          </Link>
        </nav>
      </aside>
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="hidden items-center justify-end gap-2 border-b border-gray-200 bg-white px-6 py-2 md:flex">
          <AccountMenu />
          <LanguageSwitcher />
        </header>
        <main id="main" className="flex-1 p-4 sm:p-6">
          <Outlet />
        </main>
      </div>
    </div>
  )
}
