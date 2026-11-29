import { useTranslation } from 'react-i18next'
import { apiErrorMessage } from '@/lib/apiError'

/** The backend's message for a refused action (409 / 422), next to the action. */
export function ActionError({ error }: { error: unknown }) {
  const { t } = useTranslation()
  if (!error) return null
  return (
    <p role="alert" className="text-sm text-red-600">
      {apiErrorMessage(error, t('common.errorGeneric'))}
    </p>
  )
}
