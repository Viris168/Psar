import { createContext, useContext, type ReactNode } from 'react'

export type ToastTone = 'success' | 'error' | 'info'

export interface ToastApi {
  show: (message: ReactNode, tone?: ToastTone) => void
  success: (message: ReactNode) => void
  error: (message: ReactNode) => void
}

export const ToastContext = createContext<ToastApi | null>(null)

/** Short messages after an action, e.g. toast.success(t('shop.addedToCart')). Needs <ToastProvider>. */
export function useToast(): ToastApi {
  const context = useContext(ToastContext)
  if (!context) throw new Error('useToast needs <ToastProvider>')
  return context
}
