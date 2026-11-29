import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent C replaces this page.
export function AdminOrderDetailPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.adminOrder')} owner="C" />
}
