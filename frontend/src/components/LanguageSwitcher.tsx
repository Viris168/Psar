import { useTranslation } from 'react-i18next'
import { setLanguage } from '@/i18n'

export function LanguageSwitcher() {
  const { i18n, t } = useTranslation()
  const next = i18n.language === 'km' ? 'en' : 'km'
  return (
    <button
      type="button"
      onClick={() => setLanguage(next)}
      aria-label={t('nav.switchLanguage')}
      lang={next}
      className="rounded-lg border border-gray-300 px-2 py-1 text-sm hover:bg-gray-100 focus-visible:outline-2 focus-visible:outline-emerald-600"
    >
      {next === 'km' ? 'ខ្មែរ' : 'EN'}
    </button>
  )
}
