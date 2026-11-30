import type { ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { cn } from '@/components/ui/cn'
import { localizedName } from '@/lib/localized'
import type { Category } from '@/types/api'
import type { ProductSort } from '@/types/shop'

const SORTS: ProductSort[] = ['newest', 'price_asc', 'price_desc', 'name']

interface Props {
  sort: ProductSort
  inStock: boolean
  categories?: Category[]
  /** Selected category slug; undefined = all */
  category?: string
  onSort: (sort: ProductSort) => void
  onInStock: (inStock: boolean) => void
  onCategory: (slug?: string) => void
  onClear: () => void
}

/** Desktop filter panel: sort, category and quick filters; the page keeps it sticky. */
export function ShopSidebar({ sort, inStock, categories, category, onSort, onInStock, onCategory, onClear }: Props) {
  const { t, i18n } = useTranslation()
  const filtered = sort !== 'newest' || inStock || category !== undefined

  return (
    <aside aria-label={t('shop.filters')} className="max-h-[calc(100vh-6rem)] overflow-y-auto rounded-2xl border border-gray-200 bg-white p-5 shadow-sm">
      <div className="flex items-center justify-between">
        <h2 className="text-lg font-bold">{t('shop.filters')}</h2>
        {filtered && (
          <button type="button" onClick={onClear} className="text-sm font-medium text-emerald-700 hover:underline">
            {t('shop.clearAll')}
          </button>
        )}
      </div>

      <RadioGroup legend={t('shop.sortBy')}>
        {SORTS.map((value) => (
          <Radio key={value} name="sort" checked={sort === value} onChange={() => onSort(value)}>
            {t(`shop.sort.${value}`)}
          </Radio>
        ))}
      </RadioGroup>

      {categories && categories.length > 0 && (
        <RadioGroup legend={t('shop.category')}>
          <Radio name="category" checked={!category} onChange={() => onCategory(undefined)}>
            {t('catalog.all')}
          </Radio>
          {categories.map((item) => (
            <Radio key={item.slug} name="category" checked={category === item.slug} onChange={() => onCategory(item.slug)}>
              {localizedName(item, i18n.language)}
            </Radio>
          ))}
        </RadioGroup>
      )}

      <div className="mt-6">
        <h3 className="text-sm font-semibold">{t('shop.quickFilters')}</h3>
        <div className="mt-3 flex flex-wrap gap-2">
          <button
            type="button"
            aria-pressed={inStock}
            onClick={() => onInStock(!inStock)}
            className={cn(
              'rounded-full border px-4 py-1.5 text-sm font-medium transition focus-visible:outline-2 focus-visible:outline-emerald-600',
              inStock ? 'border-emerald-700 bg-emerald-700 text-white' : 'border-gray-300 bg-white hover:border-gray-400',
            )}
          >
            {t('shop.inStock')}
          </button>
        </div>
      </div>
    </aside>
  )
}

function RadioGroup({ legend, children }: { legend: string; children: ReactNode }) {
  return (
    <fieldset className="mt-6">
      <legend className="text-sm font-semibold">{legend}</legend>
      <div className="mt-2 space-y-0.5">{children}</div>
    </fieldset>
  )
}

function Radio({ name, checked, onChange, children }: { name: string; checked: boolean; onChange: () => void; children: ReactNode }) {
  return (
    <label className="flex cursor-pointer items-center gap-3 rounded-lg px-1 py-1.5 text-sm hover:bg-gray-50">
      <input
        type="radio"
        name={name}
        checked={checked}
        onChange={onChange}
        className="peer sr-only"
      />
      <span
        aria-hidden="true"
        className={cn(
          'flex h-5 w-5 shrink-0 items-center justify-center rounded-full border-2 transition peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-emerald-600',
          checked ? 'border-emerald-700' : 'border-gray-400',
        )}
      >
        {checked && <span className="h-2.5 w-2.5 rounded-full bg-emerald-700" />}
      </span>
      <span className={cn(checked ? 'font-medium text-gray-900' : 'text-gray-700')}>{children}</span>
    </label>
  )
}
