import { useId, useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { useNavigate, useSearchParams } from 'react-router-dom'
import { cn } from '@/components/ui/cn'

/** Submits to the home page as /?q=… (the home page does the search). */
export function SearchBox({ className }: { className?: string }) {
  const { t } = useTranslation()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const [value, setValue] = useState(params.get('q') ?? '')
  const id = useId()

  const submit = (event: FormEvent) => {
    event.preventDefault()
    const q = value.trim()
    navigate(q ? `/?q=${encodeURIComponent(q)}` : '/')
  }

  return (
    <form role="search" onSubmit={submit} className={cn('relative', className)}>
      <label htmlFor={id} className="sr-only">
        {t('nav.search')}
      </label>
      <input
        id={id}
        type="search"
        value={value}
        onChange={(event) => setValue(event.target.value)}
        placeholder={t('nav.searchPlaceholder')}
        className="h-10 w-full rounded-lg border border-gray-300 bg-gray-50 pl-3 pr-10 text-sm focus:bg-white focus:outline-2 focus:outline-emerald-600"
      />
      <button type="submit" className="absolute right-1 top-1 flex h-8 w-8 items-center justify-center rounded-md text-gray-500 hover:bg-gray-100" aria-label={t('nav.search')}>
        <svg aria-hidden viewBox="0 0 24 24" className="h-4 w-4" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round">
          <circle cx="11" cy="11" r="7" />
          <path d="m20 20-3.5-3.5" />
        </svg>
      </button>
    </form>
  )
}
