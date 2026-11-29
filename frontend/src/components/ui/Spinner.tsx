import { useTranslation } from 'react-i18next'
import { cn } from '@/components/ui/cn'

export function Spinner({ size = 'md', className }: { size?: 'sm' | 'md' | 'lg'; className?: string }) {
  const dimension = { sm: 'h-4 w-4', md: 'h-6 w-6', lg: 'h-10 w-10' }[size]
  return (
    <span
      aria-hidden
      className={cn('inline-block animate-spin rounded-full border-2 border-current border-t-transparent', dimension, className)}
    />
  )
}

/** A full-width loading block with a screen-reader label. */
export function LoadingState({ label }: { label?: string }) {
  const { t } = useTranslation()
  return (
    <div role="status" className="flex items-center justify-center gap-3 py-12 text-gray-500">
      <Spinner />
      <span>{label ?? t('common.loading')}</span>
    </div>
  )
}
