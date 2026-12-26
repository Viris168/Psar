import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { Button, Input } from '@/components/ui'
import type { ReportRange } from '@/types/reports'

function validDate(value: string) {
  return /^\d{4}-\d{2}-\d{2}$/.test(value) && value >= '0001-01-01' &&
    Number.isFinite(Date.parse(value)) && new Date(value).toISOString().startsWith(value)
}

export function RangeFilter({ range, onApply }: { range: ReportRange; onApply: (range: ReportRange) => void }) {
  const { t } = useTranslation()
  const [draft, setDraft] = useState(range)
  const [invalid, setInvalid] = useState(false)

  return (
    <form noValidate className="flex flex-wrap items-end gap-3" onSubmit={(event) => {
      event.preventDefault()
      const { from, to } = draft
      // ISO dates parse at UTC midnight. The inclusive range may span 365 midnight boundaries.
      if (!validDate(from) || !validDate(to) || from > to || Date.parse(to) - Date.parse(from) > 365 * 86400000) {
        setInvalid(true)
        return
      }
      onApply(draft)
    }}>
      {(['from', 'to'] as const).map((field) => (
        <label key={field} className="min-w-0 basis-40 grow space-y-1 text-sm font-medium sm:grow-0">
          <span>{t('staff.filters.' + field)}</span>
          <Input type="date" required value={draft[field]} aria-invalid={invalid}
            aria-describedby={invalid ? 'range-error' : undefined}
            onChange={(event) => {
              setInvalid(false)
              setDraft({ ...draft, [field]: event.target.value })
            }} />
        </label>
      ))}
      <Button type="submit">{t('dashboard.apply')}</Button>
      {invalid && <p id="range-error" role="alert" className="basis-full text-sm text-red-700">{t('dashboard.invalid')}</p>}
    </form>
  )
}
