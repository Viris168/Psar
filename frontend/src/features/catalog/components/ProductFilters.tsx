import { useTranslation } from 'react-i18next'
import { Listbox } from '@/components/ui'
import type { ProductSort } from '@/types/shop'

const SORTS: ProductSort[] = ['newest', 'price_asc', 'price_desc', 'name']

interface Props {
  sort: ProductSort
  inStock: boolean
  onSort: (sort: ProductSort) => void
  onInStock: (inStock: boolean) => void
}

/** Sort + "in stock only" for the product list. */
export function ProductFilters({ sort, inStock, onSort, onInStock }: Props) {
  const { t } = useTranslation()
  return (
    <div className="flex flex-wrap items-center gap-3">
      <div className="flex items-center gap-2 text-sm">
        <span className="text-gray-500">{t('shop.sortLabel')}</span>
        <Listbox
          value={sort}
          onChange={onSort}
          aria-label={t('shop.sortLabel')}
          options={SORTS.map((value) => ({ value, label: t(`shop.sort.${value}`) }))}
          className="w-44"
        />
      </div>
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" checked={inStock} onChange={(event) => onInStock(event.target.checked)} className="h-4 w-4 accent-emerald-700" />
        {t('shop.inStockOnly')}
      </label>
    </div>
  )
}
