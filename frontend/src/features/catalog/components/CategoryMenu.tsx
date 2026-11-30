import { useCallback, useEffect, useId, useRef, useState, type FocusEvent, type ReactNode } from 'react'
import { useTranslation } from 'react-i18next'
import { cn } from '@/components/ui/cn'
import { localizedName } from '@/lib/localized'
import type { Category } from '@/types/api'

interface Props {
  categories: Category[]
  /** Selected category slug (top level or subcategory); undefined = all */
  selected?: string
  onSelect: (slug?: string) => void
}

/** Delay before the panel closes, so the pointer can cross the gap between the row and the panel. */
const CLOSE_DELAY_MS = 150

/**
 * Category list for the sidebar. Hovering (or focusing) a category with subcategories opens a panel
 * beside the sidebar listing them. The panel is position: fixed so the sidebar's scroll box doesn't clip it.
 */
export function CategoryMenu({ categories, selected, onSelect }: Props) {
  const { t, i18n } = useTranslation()
  const [openSlug, setOpenSlug] = useState<string>()
  const [position, setPosition] = useState({ top: 0, left: 0, minHeight: 0 })
  const rootRef = useRef<HTMLDivElement>(null)
  const closeTimer = useRef<number | undefined>(undefined)
  const panelId = useId()

  const place = useCallback(() => {
    const root = rootRef.current
    if (!root) return
    const list = root.getBoundingClientRect()
    const sidebar = (root.closest('aside') ?? root).getBoundingClientRect()
    setPosition({ top: list.top, left: sidebar.right + 8, minHeight: list.height })
  }, [])

  const cancelClose = () => window.clearTimeout(closeTimer.current)
  const open = (category: Category) => {
    cancelClose()
    if (category.children.length === 0) {
      setOpenSlug(undefined)
      return
    }
    place()
    setOpenSlug(category.slug)
  }
  const scheduleClose = () => {
    cancelClose()
    closeTimer.current = window.setTimeout(() => setOpenSlug(undefined), CLOSE_DELAY_MS)
  }
  const choose = (slug?: string) => {
    cancelClose()
    setOpenSlug(undefined)
    onSelect(slug)
  }

  useEffect(() => {
    if (!openSlug) return
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') setOpenSlug(undefined)
    }
    window.addEventListener('scroll', place, true)
    window.addEventListener('resize', place)
    document.addEventListener('keydown', onKey)
    return () => {
      window.removeEventListener('scroll', place, true)
      window.removeEventListener('resize', place)
      document.removeEventListener('keydown', onKey)
    }
  }, [openSlug, place])

  useEffect(() => cancelClose, [])

  const isActive = (category: Category) =>
    selected === category.slug || category.children.some((child) => child.slug === selected)

  return (
    <div ref={rootRef}>
      <ul className="space-y-0.5">
        <li>
          <Row active={!selected} onClick={() => choose(undefined)} onPointerEnter={() => setOpenSlug(undefined)}>
            <Avatar label={t('catalog.all')} />
            {t('catalog.all')}
          </Row>
        </li>
        {categories.map((category) => {
          const name = localizedName(category, i18n.language)
          const expanded = openSlug === category.slug
          const onBlur = (event: FocusEvent<HTMLLIElement>) => {
            if (!event.currentTarget.contains(event.relatedTarget)) scheduleClose()
          }
          return (
            <li
              key={category.slug}
              onPointerEnter={() => open(category)}
              onPointerLeave={scheduleClose}
              onFocus={() => open(category)}
              onBlur={onBlur}
            >
              <Row
                active={isActive(category)}
                highlighted={expanded}
                onClick={() => choose(category.slug)}
                aria-expanded={category.children.length > 0 ? expanded : undefined}
                aria-controls={expanded ? panelId : undefined}
              >
                <Avatar label={name} imageUrl={category.imageUrl} />
                <span className="flex-1 truncate">{name}</span>
                {category.children.length > 0 && <Chevron />}
              </Row>

              {expanded && (
                <div
                  id={panelId}
                  role="group"
                  aria-label={name}
                  style={{ top: position.top, left: position.left, minHeight: position.minHeight }}
                  className="fixed z-40 w-72 rounded-2xl border border-gray-200 bg-white p-3 shadow-xl"
                >
                  <button
                    type="button"
                    onClick={() => choose(category.slug)}
                    className="mb-1 w-full rounded-lg px-3 py-2 text-left text-sm font-semibold text-emerald-800 hover:bg-emerald-50 focus-visible:bg-emerald-50 focus-visible:outline-none"
                  >
                    {t('shop.allIn', { name })} →
                  </button>
                  <ul className="space-y-0.5">
                    {category.children.map((child) => {
                      const childName = localizedName(child, i18n.language)
                      return (
                        <li key={child.slug}>
                          <Row active={selected === child.slug} onClick={() => choose(child.slug)}>
                            <Avatar label={childName} imageUrl={child.imageUrl} />
                            {childName}
                          </Row>
                        </li>
                      )
                    })}
                  </ul>
                </div>
              )}
            </li>
          )
        })}
      </ul>
    </div>
  )
}

interface RowProps {
  active: boolean
  highlighted?: boolean
  onClick: () => void
  onPointerEnter?: () => void
  children: ReactNode
  'aria-expanded'?: boolean
  'aria-controls'?: string
}

function Row({ active, highlighted, children, ...props }: RowProps) {
  return (
    <button
      type="button"
      aria-current={active ? 'true' : undefined}
      className={cn(
        'flex w-full items-center gap-3 rounded-lg px-2 py-1.5 text-left text-sm transition focus-visible:outline-2 focus-visible:outline-emerald-600',
        active ? 'bg-emerald-50 font-semibold text-emerald-900' : 'text-gray-700 hover:bg-gray-50',
        highlighted && !active && 'bg-gray-100',
      )}
      {...props}
    >
      {children}
    </button>
  )
}

/** Category image, or its first letter when it has none. */
function Avatar({ label, imageUrl }: { label: string; imageUrl?: string | null }) {
  return imageUrl ? (
    <img src={imageUrl} alt="" className="h-7 w-7 shrink-0 rounded-md object-cover" />
  ) : (
    <span aria-hidden="true" className="flex h-7 w-7 shrink-0 items-center justify-center rounded-md bg-emerald-50 text-xs font-bold text-emerald-700">
      {label.charAt(0)}
    </span>
  )
}

function Chevron() {
  return (
    <svg viewBox="0 0 20 20" fill="none" stroke="currentColor" strokeWidth={1.75} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" className="h-4 w-4 shrink-0 text-gray-400">
      <path d="m8 6 4 4-4 4" />
    </svg>
  )
}
