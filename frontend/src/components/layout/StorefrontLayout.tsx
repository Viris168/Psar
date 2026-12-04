import { Link, Outlet } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { LanguageSwitcher } from '@/components/LanguageSwitcher'
import { AccountMenu } from '@/components/layout/AccountMenu'
import { CartButton, FavoritesButton, NotificationBell } from '@/components/layout/HeaderIcons'
import { SearchBox } from '@/components/layout/SearchBox'

export function StorefrontLayout() {
  const { t } = useTranslation()
  return (
    <div className="flex min-h-screen flex-col">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-2 focus:top-2 focus:z-50 focus:rounded focus:bg-white focus:px-3 focus:py-2">
        {t('nav.skipToContent')}
      </a>
      <header className="sticky top-0 z-30 border-b border-gray-200 bg-white/95 backdrop-blur">
        <div className="mx-auto flex max-w-6xl items-center gap-3 px-4 py-2">
          <Link to="/" className="shrink-0 text-xl font-bold text-emerald-700">
            {t('app.name')}
          </Link>
          <SearchBox className="hidden flex-1 md:block md:max-w-md" />
          <div className="ml-auto flex items-center gap-1">
            <FavoritesButton />
            <CartButton />
            <NotificationBell />
            <AccountMenu />
            <LanguageSwitcher />
          </div>
        </div>
        <div className="px-4 pb-2 md:hidden">
          <SearchBox />
        </div>
      </header>
      <main id="main" className="mx-auto w-full max-w-6xl flex-1 px-4 py-6 sm:py-8">
        <Outlet />
      </main>
      <footer className="border-t border-gray-200 bg-white py-6 text-center text-xs text-gray-500">
        {t('app.footer')}
      </footer>
    </div>
  )
}
