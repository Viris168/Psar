import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Button, Input, Label } from '@/components/ui'

interface Props {
  label: string
  /** The code the quote uses now ('' = none) */
  applied: string
  onApply: (code: string) => void
  /** What the quote said about the applied code */
  status?: { applied: boolean; reason: string | null; detail?: string | null } | null
  id: string
  /** Apply with an empty box calls this instead (e.g. to choose from the customer's own codes) */
  onBrowse?: () => void
}

/** A coupon / voucher input: Apply sends it to the quote, Remove takes it off. */
export function CodeField({ label, applied, onApply, status, id, onBrowse }: Props) {
  const { t } = useTranslation()
  const [value, setValue] = useState(applied)
  // A code applied from outside (e.g. picked in a dialog) shows in the box.
  const [shown, setShown] = useState(applied)
  if (applied !== shown) {
    setShown(applied)
    setValue(applied)
  }

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const code = value.trim().toUpperCase()
    if (code) onApply(code)
    else onBrowse?.()
  }

  return (
    <form onSubmit={submit} className="space-y-1">
      <Label htmlFor={id}>{label}</Label>
      <div className="flex gap-2">
        <Input id={id} value={value} maxLength={30} autoCapitalize="characters" onChange={(event) => setValue(event.target.value)} aria-describedby={applied ? `${id}-status` : undefined} />
        {applied && value.trim().toUpperCase() === applied ? (
          <Button
            variant="secondary"
            onClick={() => {
              setValue('')
              onApply('')
            }}
          >
            {t('shop.checkout.removeCode')}
          </Button>
        ) : (
          <Button type="submit" variant="secondary" disabled={!value.trim() && !onBrowse}>
            {!value.trim() && onBrowse ? t('shop.checkout.selectCode') : t('shop.checkout.applyCode')}
          </Button>
        )}
      </div>
      {applied && status && (
        <p id={`${id}-status`} aria-live="polite" className={status.applied ? 'text-sm text-emerald-700' : 'text-sm text-amber-700'}>
          {status.applied ? t('shop.checkout.codeApplied', { code: applied, detail: status.detail ?? '' }) : (status.reason ?? t('shop.checkout.codeNotApplied'))}
        </p>
      )}
    </form>
  )
}
