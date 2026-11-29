import { useEffect, useId, useRef, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/Button'

interface DialogProps {
  open: boolean
  title: ReactNode
  children?: ReactNode
  onClose: () => void
  /** Buttons; default none */
  footer?: ReactNode
}

/** A modal: Escape and the backdrop close it, focus moves into it and back. */
export function Dialog({ open, title, children, onClose, footer }: DialogProps) {
  const titleId = useId()
  const panel = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const previous = document.activeElement as HTMLElement | null
    const focusable = panel.current?.querySelector<HTMLElement>('input, select, textarea, button:not([data-close])')
    ;(focusable ?? panel.current)?.focus()
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose()
    }
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      previous?.focus()
    }
  }, [open, onClose])

  if (!open) return null
  return (
    <div className="fixed inset-0 z-50 flex items-end justify-center bg-gray-900/50 p-4 sm:items-center" onMouseDown={onClose}>
      <div
        ref={panel}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        onMouseDown={(event) => event.stopPropagation()}
        className="w-full max-w-md rounded-xl bg-white p-5 shadow-xl focus:outline-none"
      >
        <h2 id={titleId} className="text-lg font-semibold">
          {title}
        </h2>
        {children && <div className="mt-3 text-sm text-gray-700">{children}</div>}
        {footer && <div className="mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end">{footer}</div>}
      </div>
    </div>
  )
}

interface ConfirmDialogProps {
  open: boolean
  title: ReactNode
  /** Extra content, e.g. a reason field */
  children?: ReactNode
  confirmLabel?: ReactNode
  tone?: 'primary' | 'danger'
  /** While the action runs: confirm shows a spinner, nothing closes */
  pending?: boolean
  confirmDisabled?: boolean
  onConfirm: () => void
  onCancel: () => void
}

export function ConfirmDialog({ open, title, children, confirmLabel, tone = 'primary', pending = false, confirmDisabled, onConfirm, onCancel }: ConfirmDialogProps) {
  const { t } = useTranslation()
  const close = () => {
    if (!pending) onCancel()
  }
  return (
    <Dialog
      open={open}
      title={title}
      onClose={close}
      footer={
        <>
          <Button variant="secondary" data-close onClick={close} disabled={pending}>
            {t('common.cancel')}
          </Button>
          <Button variant={tone} onClick={onConfirm} loading={pending} disabled={confirmDisabled}>
            {confirmLabel ?? t('common.confirm')}
          </Button>
        </>
      }
    >
      {children}
    </Dialog>
  )
}
