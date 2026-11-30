import { useTranslation } from 'react-i18next'
import { Select } from '@/components/ui'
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
      <label className="flex items-center gap-2 text-sm">
        <span className="text-gray-500">{t('shop.sortLabel')}</span>
        <Select
          value={sort}
          onChange={(event) => onSort(event.target.value as ProductSort)}
          className="h-9! w-auto rounded-full! pl-4! font-medium shadow-sm"
        >
          {SORTS.map((value) => (
            <option key={value} value={value}>
              {t(`shop.sort.${value}`)}
            </option>
          ))}
        </Select>
      </label>
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" checked={inStock} onChange={(event) => onInStock(event.target.checked)} className="h-4 w-4 accent-emerald-700" />
        {t('shop.inStockOnly')}
      </label>
    </div>
  )
}
