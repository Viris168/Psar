import { useCallback, useMemo, useRef, useState, type ReactNode } from 'react'
import { cn } from '@/components/ui/cn'
import { ToastContext, type ToastApi, type ToastTone as Tone } from '@/components/ui/useToast'

interface ToastItem {
  id: number
  message: ReactNode
  tone: Tone
}

const TONES: Record<Tone, string> = {
  success: 'bg-emerald-700 text-white',
  error: 'bg-red-600 text-white',
  info: 'bg-gray-900 text-white',
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([])
  const nextId = useRef(1)

  const show = useCallback((message: ReactNode, tone: Tone = 'info') => {
    const id = nextId.current++
    setToasts((current) => [...current, { id, message, tone }])
    setTimeout(() => setToasts((current) => current.filter((toast) => toast.id !== id)), 4000)
  }, [])

  const api = useMemo<ToastApi>(
    () => ({ show, success: (message) => show(message, 'success'), error: (message) => show(message, 'error') }),
    [show],
  )

  return (
    <ToastContext.Provider value={api}>
      {children}
      <div aria-live="polite" className="pointer-events-none fixed inset-x-0 bottom-4 z-50 flex flex-col items-center gap-2 px-4">
        {toasts.map((toast) => (
          <div key={toast.id} role="status" className={cn('pointer-events-auto rounded-lg px-4 py-2 text-sm shadow-lg', TONES[toast.tone])}>
            {toast.message}
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  )
}
