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

  const parent = categories.find((category) => category.slug === selected || category.children.some((child) => child.slug === selected))
  const subChip = (active: boolean) =>
    `whitespace-nowrap rounded-full border px-3 py-1 text-xs transition ${
      active ? 'border-emerald-700 bg-emerald-50 font-medium text-emerald-800' : 'border-gray-200 bg-white text-gray-700 hover:bg-gray-100'
    }`

  return (
    <div className="space-y-2">
      <div role="tablist" className="flex gap-2 overflow-x-auto pb-1">
        <button role="tab" aria-selected={!selected} className={chip(!selected)} onClick={() => onSelect(undefined)}>
          {t('catalog.all')}
        </button>
        {categories.map((category) => (
          <button
            key={category.slug}
            role="tab"
            aria-selected={parent?.slug === category.slug}
            className={chip(parent?.slug === category.slug)}
            onClick={() => onSelect(category.slug)}
          >
            {localizedName(category, i18n.language)}
          </button>
        ))}
      </div>
      {parent && parent.children.length > 0 && (
        <div aria-label={localizedName(parent, i18n.language)} className="flex gap-2 overflow-x-auto pb-1">
          <button type="button" aria-pressed={selected === parent.slug} className={subChip(selected === parent.slug)} onClick={() => onSelect(parent.slug)}>
            {t('shop.allIn', { name: localizedName(parent, i18n.language) })}
          </button>
          {parent.children.map((child) => (
            <button key={child.slug} type="button" aria-pressed={selected === child.slug} className={subChip(selected === child.slug)} onClick={() => onSelect(child.slug)}>
              {localizedName(child, i18n.language)}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
