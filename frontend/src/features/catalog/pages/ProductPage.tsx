import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent A replaces this page.
export function ProductPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.product')} owner="A" />
}
