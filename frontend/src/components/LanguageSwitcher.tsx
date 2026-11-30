import { useId } from 'react'
import { useTranslation } from 'react-i18next'
import { setLanguage } from '@/i18n'

// Inline SVG, not emoji: Windows renders flag emoji as plain letters ("KH").
function CambodiaFlag() {
  return (
    <svg viewBox="0 0 30 20" aria-hidden="true" className="h-full w-full">
      <rect width="30" height="20" fill="#032ea1" />
      <rect y="5" width="30" height="10" fill="#e00025" />
      {/* Angkor Wat */}
      <path
        d="M9 13.5h12v-1h-1V11h-1l-.6-2.2-.6 2.2h-1.3v-1L15 6.8 13.5 10v1h-1.3l-.6-2.2L11 11h-1v1.5H9z"
        fill="#fff"
      />
    </svg>
  )
}

function UnitedKingdomFlag() {
  const id = useId()
  return (
    <svg viewBox="0 0 60 30" preserveAspectRatio="xMidYMid slice" aria-hidden="true" className="h-full w-full">
      <clipPath id={`${id}-t`}>
        <path d="M30 15h30v15zv15H0zH0V0zV0h30z" />
      </clipPath>
      <rect width="60" height="30" fill="#012169" />
      <path d="M0 0l60 30m0-30L0 30" stroke="#fff" strokeWidth="6" />
      <path d="M0 0l60 30m0-30L0 30" clipPath={`url(#${id}-t)`} stroke="#c8102e" strokeWidth="4" />
      <path d="M30 0v30M0 15h60" stroke="#fff" strokeWidth="10" />
      <path d="M30 0v30M0 15h60" stroke="#c8102e" strokeWidth="6" />
    </svg>
  )
}

export function LanguageSwitcher() {
  const { i18n, t } = useTranslation()
  const next = i18n.language === 'km' ? 'en' : 'km'
  return (
    <button
      type="button"
      onClick={() => setLanguage(next)}
      aria-label={t('nav.switchLanguage')}
      title={next === 'km' ? 'ខ្មែរ' : 'English'}
      lang={next}
      className="flex h-8 w-10 items-center justify-center rounded-lg border border-gray-300 hover:bg-gray-100 focus-visible:outline-2 focus-visible:outline-emerald-600"
    >
      <span className="block h-4 w-6 overflow-hidden rounded-[3px] ring-1 ring-black/10">
        {next === 'km' ? <CambodiaFlag /> : <UnitedKingdomFlag />}
      </span>
    </button>
  )
}
