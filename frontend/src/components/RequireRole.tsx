import type { ReactNode } from 'react'
import { Navigate, useLocation } from 'react-router-dom'
import { LoadingState } from '@/components/ui/Spinner'
import { useAuthState } from '@/lib/auth'
import type { Role } from '@/types/api'

/**
 * UI guard only. The backend (@PreAuthorize, ownership checks) is the real protection.
 * Logged out → /login?next=here; wrong role → home. Without `roles` any logged-in user passes.
 */
export function RequireRole({ roles, children }: { roles?: Role[]; children: ReactNode }) {
  const { status, user } = useAuthState()
  const location = useLocation()
  if (status === 'loading') return <LoadingState />
  if (!user) {
    const next = encodeURIComponent(location.pathname + location.search)
    return <Navigate to={`/login?next=${next}`} replace />
  }
  if (roles && !roles.includes(user.role)) return <Navigate to="/" replace />
  return <>{children}</>
}

/** Login / register: a logged-in user goes home instead. */
export function GuestOnly({ children }: { children: ReactNode }) {
  const { status, user } = useAuthState()
  if (status === 'loading') return <LoadingState />
  if (user) return <Navigate to="/" replace />
  return <>{children}</>
}
