import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent C replaces this page.
export function AdminOrdersPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.adminOrders')} owner="C" />
}
