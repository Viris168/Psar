import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Route, Routes, useLocation } from 'react-router-dom'
import { fetchMe, login } from '@/api/auth'
import { addCartItem } from '@/api/cart'
import { fetchProduct } from '@/api/catalog'
import { addFavorite, fetchFavorites, removeFavorite } from '@/api/favorites'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { ProductPage } from '@/features/catalog/pages/ProductPage'
import { clearAuth } from '@/lib/auth'
import { renderWithProviders, signInAs } from '@/test/render'
import type { Cart, Me } from '@/types/api'
import type { ProductDetail } from '@/types/shop'

vi.mock('@/api/catalog', () => ({ fetchProduct: vi.fn(), fetchProducts: vi.fn().mockResolvedValue({ content: [] }) }))
vi.mock('@/api/cart', () => ({ addCartItem: vi.fn(), fetchCart: vi.fn(), updateCartItem: vi.fn(), removeCartItem: vi.fn(), clearCart: vi.fn() }))
vi.mock('@/api/favorites', () => ({ fetchFavorites: vi.fn(), addFavorite: vi.fn(), removeFavorite: vi.fn() }))
vi.mock('@/api/auth', () => ({ login: vi.fn(), fetchMe: vi.fn(), register: vi.fn(), logout: vi.fn() }))

const RICE: ProductDetail = {
  publicId: 'rice-id',
  slug: 'jasmine-rice-5kg',
  sku: 'RICE-5',
  name: 'Jasmine rice 5 kg',
  nameKh: 'អង្ករម្លិះ ៥ គីឡូ',
  description: 'Fragrant rice from Battambang.',
  sellPrice: 7.5,
  unit: 'bag',
  inStock: true,
  images: [],
  breadcrumb: [{ slug: 'food', name: 'Food', nameKh: null }],
}

const CART: Cart = { items: [], totalQuantity: 2, subtotal: 15 }

function CurrentUrl() {
  const location = useLocation()
  return <p data-testid="url">{location.pathname + location.search}</p>
}

function App() {
  return (
    <>
      <Routes>
        <Route path="/products/:slug" element={<ProductPage />} />
        <Route path="/login" element={<LoginPage />} />
      </Routes>
      <CurrentUrl />
    </>
  )
}

describe('ProductPage', () => {
  beforeEach(() => {
    vi.mocked(fetchProduct).mockResolvedValue(RICE)
    vi.mocked(addCartItem).mockResolvedValue(CART)
    vi.mocked(fetchFavorites).mockResolvedValue([])
    vi.mocked(addFavorite).mockResolvedValue()
    vi.mocked(removeFavorite).mockResolvedValue()
  })

  afterEach(() => clearAuth())

  it('addToCart_loggedOut_logsInAndComesBackWithTheItemAdded', async () => {
    clearAuth()
    const user = userEvent.setup()
    vi.mocked(login).mockResolvedValue({ accessToken: 'a', refreshToken: 'r', tokenType: 'Bearer', expiresIn: 900 })
    vi.mocked(fetchMe).mockResolvedValue({ ...signInAs('CUSTOMER'), email: 'buyer@psar.test' } satisfies Me)
    clearAuth() // signInAs only built the Me; start logged out

    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })
    await screen.findByRole('heading', { name: 'Jasmine rice 5 kg' })
    await user.click(screen.getByRole('button', { name: 'Increase quantity' }))
    await user.click(screen.getByRole('button', { name: 'Add to cart' }))

    // on the login page, with the way back
    expect(await screen.findByRole('heading', { name: 'Log in' })).toBeInTheDocument()
    expect(addCartItem).not.toHaveBeenCalled()
    expect(screen.getByTestId('url')).toHaveTextContent(`/login?next=${encodeURIComponent('/products/jasmine-rice-5kg?add=2')}`)

    await user.type(screen.getByLabelText('Email'), 'buyer@psar.test')
    await user.type(screen.getByLabelText('Password'), 'secret-password')
    await user.click(screen.getByRole('button', { name: 'Log in' }))

    // back on the product, the item added once, the ?add param gone
    await screen.findByRole('heading', { name: 'Jasmine rice 5 kg' })
    await waitFor(() => expect(addCartItem).toHaveBeenCalledWith('rice-id', 2))
    expect(addCartItem).toHaveBeenCalledTimes(1)
    expect(await screen.findByText('Added 2 items to your cart.')).toBeInTheDocument()
    expect(screen.getByTestId('url')).toHaveTextContent(/^\/products\/jasmine-rice-5kg$/)
  })

  it('addToCart_customer_addsTheChosenQuantity', async () => {
    signInAs('CUSTOMER')
    const user = userEvent.setup()
    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })

    await user.click(await screen.findByRole('button', { name: 'Add to cart' }))

    await waitFor(() => expect(addCartItem).toHaveBeenCalledWith('rice-id', 1))
    expect(screen.getByText('$7.50')).toBeInTheDocument()
  })

  it('render_staff_cannotAddToCart', async () => {
    signInAs('STAFF')
    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })

    expect(await screen.findByRole('button', { name: 'Add to cart' })).toBeDisabled()
  })

  it('favorites_loggedOut_goesToLoginAndBack', async () => {
    const user = userEvent.setup()
    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })

    await user.click(await screen.findByRole('button', { name: 'Add Jasmine rice 5 kg to favorites' }))

    expect(addFavorite).not.toHaveBeenCalled()
    expect(screen.getByTestId('url')).toHaveTextContent(`/login?next=${encodeURIComponent('/products/jasmine-rice-5kg')}`)
  })

  it('favorites_customer_savesThenRemoves', async () => {
    signInAs('CUSTOMER')
    const user = userEvent.setup()
    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })

    const heart = await screen.findByRole('button', { name: 'Add Jasmine rice 5 kg to favorites' })
    expect(heart).toHaveAttribute('aria-pressed', 'false')
    vi.mocked(fetchFavorites).mockResolvedValue([{ ...RICE, mainImageUrl: null, category: RICE.breadcrumb[0] }])
    await user.click(heart)

    await waitFor(() => expect(addFavorite).toHaveBeenCalledWith('rice-id'))
    const saved = await screen.findByRole('button', { name: 'Remove Jasmine rice 5 kg from favorites' })
    expect(saved).toHaveAttribute('aria-pressed', 'true')

    vi.mocked(fetchFavorites).mockResolvedValue([])
    await user.click(saved)
    await waitFor(() => expect(removeFavorite).toHaveBeenCalledWith('rice-id'))
    expect(await screen.findByRole('button', { name: 'Add Jasmine rice 5 kg to favorites' })).toBeInTheDocument()
  })

  it('favorites_staff_noHeart', async () => {
    signInAs('STAFF')
    renderWithProviders(<App />, { route: '/products/jasmine-rice-5kg' })

    await screen.findByRole('button', { name: 'Add to cart' })
    expect(screen.queryByRole('button', { name: /favorites/ })).not.toBeInTheDocument()
  })
})
