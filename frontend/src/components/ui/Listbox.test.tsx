import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { Listbox } from '@/components/ui/Listbox'

const OPTIONS = [
  { value: 'newest', label: 'Newest' },
  { value: 'price_asc', label: 'Price: low to high' },
  { value: 'name', label: 'Name' },
]

describe('Listbox', () => {
  it('picks an option by click', async () => {
    const onChange = vi.fn()
    render(<Listbox value="newest" options={OPTIONS} onChange={onChange} aria-label="Sort" />)

    await userEvent.click(screen.getByRole('combobox', { name: 'Sort' }))
    expect(screen.getByRole('option', { name: 'Newest' })).toHaveAttribute('aria-selected', 'true')
    await userEvent.click(screen.getByRole('option', { name: 'Name' }))

    expect(onChange).toHaveBeenCalledWith('name')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  })

  it('picks an option with the keyboard and closes on Escape', async () => {
    const onChange = vi.fn()
    render(<Listbox value="newest" options={OPTIONS} onChange={onChange} aria-label="Sort" />)
    const button = screen.getByRole('combobox', { name: 'Sort' })

    button.focus()
    await userEvent.keyboard('{ArrowDown}{Escape}')
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
    expect(onChange).not.toHaveBeenCalled()

    await userEvent.keyboard('{ArrowDown}{ArrowDown}{Enter}')
    expect(onChange).toHaveBeenCalledWith('price_asc')
  })

  it('closes when clicking outside', async () => {
    render(
      <>
        <Listbox value="newest" options={OPTIONS} onChange={vi.fn()} aria-label="Sort" />
        <p>outside</p>
      </>,
    )

    await userEvent.click(screen.getByRole('combobox', { name: 'Sort' }))
    await userEvent.click(screen.getByText('outside'))
    expect(screen.queryByRole('listbox')).not.toBeInTheDocument()
  })
})
