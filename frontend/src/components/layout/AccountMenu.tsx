import { useEffect, useRef, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate } from 'react-router-dom'
import { useAuth } from '@/hooks/useAuth'
import { isStaff } from '@/lib/auth'

const item = 'block w-full rounded-md px-3 py-2 text-left text-sm hover:bg-gray-100 focus-visible:bg-gray-100 focus-visible:outline-none'

/** Logged out: log in / register. Logged in: name → my account (customers), admin (staff), log out. */
export function AccountMenu() {
  const { t } = useTranslation()
  const { user, status, logout } = useAuth()
  const navigate = useNavigate()
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const onClick = (event: MouseEvent) => {
      if (!root.current?.contains(event.target as Node)) setOpen(false)
    }
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpen(false)
    }
    document.addEventListener('mousedown', onClick)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('mousedown', onClick)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  if (status === 'loading') return <span className="h-8 w-16 animate-pulse rounded-lg bg-gray-100" aria-hidden />

  if (!user) {
    return (
      <div className="flex items-center gap-2 text-sm">
        <Link
          to="/login"
          className="inline-flex h-9 items-center rounded-lg border border-gray-800 bg-white px-3.5 font-semibold text-gray-900 transition hover:bg-gray-900 hover:text-white"
        >
          {t('nav.login')}
        </Link>
        <Link
          to="/register"
          className="hidden h-9 items-center rounded-lg bg-emerald-700 px-7 font-semibold text-white shadow-sm transition hover:-translate-y-px hover:bg-emerald-800 hover:shadow-md active:translate-y-0 motion-reduce:transform-none sm:inline-flex"
        >
          {t('nav.register')}
        </Link>
      </div>
    )
  }

  const signOut = async () => {
    setOpen(false)
    await logout()
    navigate('/')
  }

  return (
    <div ref={root} className="relative">
      <button
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        onClick={() => setOpen((value) => !value)}
        className="flex max-w-40 items-center gap-1 rounded-lg px-2 py-1 text-sm hover:bg-gray-100 focus-visible:outline-2 focus-visible:outline-emerald-600"
      >
        <span aria-hidden className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-emerald-100 font-semibold text-emerald-800">
          {user.fullName.charAt(0).toUpperCase()}
        </span>
        <span className="hidden truncate sm:inline">{user.fullName}</span>
        <span className="sr-only sm:hidden">{t('nav.accountMenu')}</span>
      </button>
      {open && (
        <div role="menu" className="absolute right-0 z-40 mt-2 w-52 rounded-xl border border-gray-200 bg-white p-1 shadow-lg">
          <p className="truncate px-3 py-2 text-xs text-gray-500">{user.email}</p>
          {user.role === 'CUSTOMER' && (
            <>
              <Link role="menuitem" to="/account" className={item} onClick={() => setOpen(false)}>
                {t('nav.myAccount')}
              </Link>
              <Link role="menuitem" to="/chat" className={item} onClick={() => setOpen(false)}>
                {t('assistant.title')}
              </Link>
              <Link role="menuitem" to="/account/orders" className={item} onClick={() => setOpen(false)}>
                {t('nav.myOrders')}
              </Link>
              <Link role="menuitem" to="/account/favorites" className={item} onClick={() => setOpen(false)}>
                {t('nav.myFavorites')}
              </Link>
            </>
          )}
          {isStaff(user.role) && (
            <Link role="menuitem" to="/admin/orders" className={item} onClick={() => setOpen(false)}>
              {t('nav.admin')}
            </Link>
          )}
          <button role="menuitem" type="button" className={item} onClick={() => void signOut()}>
            {t('nav.logout')}
          </button>
        </div>
      )}
    </div>
  )
}
