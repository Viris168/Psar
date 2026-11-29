import { useTranslation } from 'react-i18next'

/** Dates in the UI language (Khmer uses km-KH). Shared by the account features (orders, points, membership…). */
export function useDateFormat() {
  const { i18n } = useTranslation()
  const locale = i18n.language === 'km' ? 'km-KH' : 'en-GB'
  return {
    date: (iso: string | null | undefined) =>
      iso ? new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'short', year: 'numeric' }).format(new Date(iso)) : '—',
    dateTime: (iso: string | null | undefined) =>
      iso
        ? new Intl.DateTimeFormat(locale, { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' }).format(new Date(iso))
        : '—',
  }
}
