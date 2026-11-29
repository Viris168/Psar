import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent A replaces this page.
export function OrderPaymentPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.orderPayment')} owner="A" />
}
