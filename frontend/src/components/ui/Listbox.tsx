import { useEffect, useId, useRef, useState, type KeyboardEvent } from 'react'
import { cn } from '@/components/ui/cn'

export interface ListboxOption<T extends string> {
  value: T
  label: string
}

interface Props<T extends string> {
  value: T
  options: ListboxOption<T>[]
  onChange: (value: T) => void
  'aria-label'?: string
  /** id of a visible label for the dropdown (instead of aria-label) */
  'aria-labelledby'?: string
  className?: string
  /** pill: compact toolbar control (default). field: form-field size and corners, like <Input>. */
  variant?: 'pill' | 'field'
}

/** Styled single-select dropdown; use instead of <Select> where the open list must match the design. */
export function Listbox<T extends string>({ value, options, onChange, className, variant = 'pill', ...aria }: Props<T>) {
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(0)
  const rootRef = useRef<HTMLDivElement>(null)
  const buttonRef = useRef<HTMLButtonElement>(null)
  const listId = useId()
  const selectedIndex = Math.max(
    0,
    options.findIndex((option) => option.value === value),
  )

  useEffect(() => {
    if (!open) return
    const onPointerDown = (event: PointerEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false)
    }
    document.addEventListener('pointerdown', onPointerDown)
    return () => document.removeEventListener('pointerdown', onPointerDown)
  }, [open])

  const openList = () => {
    setActive(selectedIndex)
    setOpen(true)
  }

  const choose = (index: number) => {
    onChange(options[index].value)
    setOpen(false)
    buttonRef.current?.focus()
  }

  const onKeyDown = (event: KeyboardEvent) => {
    if (!open) {
      if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(event.key)) {
        event.preventDefault()
        openList()
      }
      return
    }
    switch (event.key) {
      case 'ArrowDown':
        event.preventDefault()
        setActive((index) => Math.min(index + 1, options.length - 1))
        break
      case 'ArrowUp':
        event.preventDefault()
        setActive((index) => Math.max(index - 1, 0))
        break
      case 'Home':
        event.preventDefault()
        setActive(0)
        break
      case 'End':
        event.preventDefault()
        setActive(options.length - 1)
        break
      case 'Enter':
      case ' ':
        event.preventDefault()
        choose(active)
        break
      case 'Escape':
      case 'Tab':
        setOpen(false)
        break
    }
  }

  return (
    <div ref={rootRef} className={cn('relative inline-block', className)}>
      <button
        ref={buttonRef}
        type="button"
        role="combobox"
        aria-haspopup="listbox"
        aria-expanded={open}
        aria-controls={listId}
        aria-activedescendant={open ? `${listId}-${active}` : undefined}
        aria-label={aria['aria-label']}
        aria-labelledby={aria['aria-labelledby']}
        onClick={() => (open ? setOpen(false) : openList())}
        onKeyDown={onKeyDown}
        className={cn(
          'flex w-full cursor-pointer items-center justify-between gap-2 border bg-white pr-3 text-sm text-gray-900 shadow-sm',
          variant === 'pill' ? 'h-9 rounded-full pl-4 font-medium' : 'h-10 rounded-lg pl-3',
          'hover:border-gray-400 focus:outline-2 focus:outline-offset-0 focus:outline-emerald-600',
          open ? 'border-emerald-600' : 'border-gray-300',
        )}
      >
        <span className="truncate">{options[selectedIndex]?.label}</span>
        <svg
          viewBox="0 0 20 20"
          fill="none"
          stroke="currentColor"
          strokeWidth={1.75}
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
          className={cn('h-4 w-4 shrink-0 text-gray-500 transition-transform', open && 'rotate-180')}
        >
          <path d="m6 8 4 4 4-4" />
        </svg>
      </button>
      {open && (
        <ul
          id={listId}
          role="listbox"
          className="absolute right-0 z-20 mt-1.5 min-w-full overflow-hidden rounded-xl border border-gray-200 bg-white p-1 shadow-lg"
        >
          {options.map((option, index) => {
            const selected = index === selectedIndex
            return (
              <li
                key={option.value}
                id={`${listId}-${index}`}
                role="option"
                aria-selected={selected}
                onPointerEnter={() => setActive(index)}
                onPointerDown={(event) => event.preventDefault()}
                onClick={() => choose(index)}
                className={cn(
                  'flex cursor-pointer items-center justify-between gap-3 rounded-lg px-3 py-2 text-sm whitespace-nowrap',
                  index === active ? 'bg-emerald-50 text-emerald-900' : 'text-gray-700',
                  selected && 'font-medium text-emerald-800',
                )}
              >
                {option.label}
                <svg
                  viewBox="0 0 20 20"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth={2}
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  aria-hidden="true"
                  className={cn('h-4 w-4 text-emerald-700', !selected && 'invisible')}
                >
                  <path d="m5 10 3.5 3.5L15 7" />
                </svg>
              </li>
            )
          })}
        </ul>
      )}
    </div>
  )
}
