import { useTranslation } from 'react-i18next'
import { PlaceholderPage } from '@/components/PlaceholderPage'

// Step 0 placeholder — Agent B replaces this page.
export function MembershipPage() {
  const { t } = useTranslation()
  return <PlaceholderPage title={t('placeholder.membership')} owner="B" />
}
