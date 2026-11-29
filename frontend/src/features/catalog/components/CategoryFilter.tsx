import { useTranslation } from 'react-i18next'
import type { Category } from '@/types/api'
import { localizedName } from '@/lib/localized'

interface Props {
  categories: Category[]
  /** Selected category slug; undefined = all */
  selected?: string
  onSelect: (slug?: string) => void
}

export function CategoryFilter({ categories, selected, onSelect }: Props) {
  const { t, i18n } = useTranslation()
  const chip = (active: boolean) =>
    `whitespace-nowrap rounded-full border px-4 py-1.5 text-sm transition ${
      active ? 'border-emerald-700 bg-emerald-700 text-white' : 'border-gray-300 bg-white hover:bg-gray-100'
    }`

  return (
    <div role="tablist" className="flex gap-2 overflow-x-auto pb-1">
      <button role="tab" aria-selected={!selected} className={chip(!selected)} onClick={() => onSelect(undefined)}>
        {t('catalog.all')}
      </button>
      {categories.map((category) => (
        <button
          key={category.slug}
          role="tab"
          aria-selected={selected === category.slug}
          className={chip(selected === category.slug)}
          onClick={() => onSelect(category.slug)}
        >
          {localizedName(category, i18n.language)}
        </button>
      ))}
    </div>
  )
}
