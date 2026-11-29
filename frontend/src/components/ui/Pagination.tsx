import { useTranslation } from 'react-i18next'
import { Button } from '@/components/ui/Button'

/** Zero-based like the API's PageResponse.page. Hidden when there is only one page. */
export function Pagination({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (page: number) => void }) {
  const { t } = useTranslation()
  if (totalPages <= 1) return null
  return (
    <nav aria-label={t('common.pagination')} className="flex items-center justify-center gap-3 py-4">
      <Button variant="secondary" size="sm" disabled={page <= 0} onClick={() => onChange(page - 1)}>
        {t('common.previous')}
      </Button>
      <span className="text-sm text-gray-600">{t('common.pageOf', { page: page + 1, total: totalPages })}</span>
      <Button variant="secondary" size="sm" disabled={page >= totalPages - 1} onClick={() => onChange(page + 1)}>
        {t('common.next')}
      </Button>
    </nav>
  )
}
