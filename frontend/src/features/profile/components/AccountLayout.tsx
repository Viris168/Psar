import { useTranslation } from 'react-i18next'
import { NavLink, Outlet } from 'react-router-dom'
import { cn } from '@/components/ui'

const LINKS = [
  { to: '/account', key: 'overview', end: true },
  { to: '/account/orders', key: 'orders' },
  { to: '/account/favorites', key: 'favorites' },
  { to: '/account/notifications', key: 'notifications' },
  { to: '/account/points', key: 'points' },
  { to: '/account/rewards', key: 'rewards' },
  { to: '/account/vouchers', key: 'vouchers' },
  { to: '/account/membership', key: 'membership' },
  { to: '/account/profile', key: 'profile' },
  { to: '/account/addresses', key: 'addresses' },
] as const

/** /account/*: a scrolling tab bar on phones, a side menu from lg up. */
export function AccountLayout() {
  const { t } = useTranslation()
  return (
    <div className="flex flex-col gap-6 lg:flex-row lg:items-start">
      <nav aria-label={t('account.nav.label')} className="-mx-4 overflow-x-auto px-4 lg:sticky lg:top-20 lg:mx-0 lg:w-56 lg:shrink-0 lg:overflow-visible lg:px-0">
        <ul className="flex gap-1 lg:flex-col">
          {LINKS.map((link) => (
            <li key={link.to} className="shrink-0">
              <NavLink
                to={link.to}
                end={'end' in link}
                className={({ isActive }) =>
                  cn(
                    'block rounded-lg px-3 py-2 text-sm whitespace-nowrap focus-visible:outline-2 focus-visible:outline-emerald-600',
                    isActive ? 'bg-emerald-50 font-semibold text-emerald-800' : 'text-gray-700 hover:bg-gray-100',
                  )
                }
              >
                {t(`account.nav.${link.key}`)}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
      <div className="min-w-0 flex-1">
        <Outlet />
      </div>
    </div>
  )
}
