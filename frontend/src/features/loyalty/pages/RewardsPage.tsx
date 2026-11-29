import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent B replaces this page.
export function RewardsPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.rewards')} owner="B" />
}
