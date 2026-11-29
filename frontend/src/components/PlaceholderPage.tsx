import { useTranslation } from 'react-i18next'

/** Step 0 stand-in for a page an agent builds. Delete the usage when the real page lands. */
export function PlaceholderPage({ title, owner }: { title: string; owner: 'A' | 'B' | 'C' }) {
  const { t } = useTranslation()
  return (
    <section className="space-y-2">
      <h1 className="text-2xl font-semibold">{title}</h1>
      <p className="text-sm text-gray-500">{t('common.comingSoon', { owner })}</p>
    </section>
  )
}
