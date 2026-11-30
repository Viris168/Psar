import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { CategoryMenu } from '@/features/catalog/components/CategoryMenu'
import type { Category } from '@/types/api'

const category = (slug: string, name: string, children: Category[] = []): Category => ({ slug, name, nameKh: null, imageUrl: null, children })

const CATEGORIES = [
  category('drinks', 'Drinks', [category('juice', 'Juice'), category('coffee-tea', 'Coffee & Tea')]),
  category('rice-grains', 'Rice & Grains'),
]

describe('CategoryMenu', () => {
  it('opens the subcategory panel on hover and picks a subcategory', async () => {
    const onSelect = vi.fn()
    render(<CategoryMenu categories={CATEGORIES} onSelect={onSelect} />)

    expect(screen.queryByRole('group', { name: 'Drinks' })).not.toBeInTheDocument()
    await userEvent.hover(screen.getByRole('button', { name: 'Drinks' }))
    const panel = screen.getByRole('group', { name: 'Drinks' })
    expect(screen.getByRole('button', { name: 'Drinks' })).toHaveAttribute('aria-expanded', 'true')

    await userEvent.click(screen.getByRole('button', { name: 'Coffee & Tea' }))
    expect(onSelect).toHaveBeenCalledWith('coffee-tea')
    expect(panel).not.toBeInTheDocument()
  })

  it('picks the parent from the row or from "All …" in the panel', async () => {
    const onSelect = vi.fn()
    render(<CategoryMenu categories={CATEGORIES} onSelect={onSelect} />)

    await userEvent.hover(screen.getByRole('button', { name: 'Drinks' }))
    await userEvent.click(screen.getByRole('button', { name: 'All Drinks →' }))
    expect(onSelect).toHaveBeenLastCalledWith('drinks')

    await userEvent.click(screen.getByRole('button', { name: 'Drinks' }))
    expect(onSelect).toHaveBeenLastCalledWith('drinks')
  })

  it('has no panel for a category without subcategories', async () => {
    render(<CategoryMenu categories={CATEGORIES} onSelect={vi.fn()} />)

    await userEvent.hover(screen.getByRole('button', { name: 'Rice & Grains' }))
    expect(screen.queryByRole('group')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Rice & Grains' })).not.toHaveAttribute('aria-expanded')
  })

  it('closes after the pointer leaves, and on Escape', async () => {
    render(<CategoryMenu categories={CATEGORIES} onSelect={vi.fn()} />)
    const drinks = screen.getByRole('button', { name: 'Drinks' })

    await userEvent.hover(drinks)
    await userEvent.unhover(drinks)
    // stays open for a moment so the pointer can reach the panel
    expect(screen.getByRole('group', { name: 'Drinks' })).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('group', { name: 'Drinks' })).not.toBeInTheDocument())

    await userEvent.hover(drinks)
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('group', { name: 'Drinks' })).not.toBeInTheDocument()
  })

  it('marks the parent active when one of its subcategories is selected', () => {
    render(<CategoryMenu categories={CATEGORIES} selected="juice" onSelect={vi.fn()} />)
    expect(screen.getByRole('button', { name: 'Drinks' })).toHaveAttribute('aria-current', 'true')
    expect(screen.getByRole('button', { name: 'All' })).not.toHaveAttribute('aria-current')
  })
})
