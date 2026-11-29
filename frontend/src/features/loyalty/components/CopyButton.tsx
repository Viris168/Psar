import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui'

/** Copies {@code text} (a voucher code) and says so for a moment. */
export function CopyButton({ text, label }: { text: string; label?: string }) {
  const { t } = useTranslation()
  const [state, setState] = useState<'idle' | 'copied' | 'failed'>('idle')
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text)
      setState('copied')
    } catch {
      setState('failed')
    }
    setTimeout(() => setState('idle'), 2000)
  }
  return (
    <Button variant="secondary" size="sm" onClick={() => void copy()} aria-label={label ?? t('account.copy.label', { text })}>
      <span aria-live="polite">{state === 'copied' ? t('account.copy.done') : state === 'failed' ? t('account.copy.failed') : t('account.copy.button')}</span>
    </Button>
  )
}
