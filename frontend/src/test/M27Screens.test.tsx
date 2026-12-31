import { fireEvent, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api } from '@/api/client'
import { ProductCard } from '@/features/catalog/components/ProductCard'
import { QuoteSummary } from '@/features/checkout/components/QuoteSummary'
import { DashboardPage } from '@/features/dashboard/DashboardPage'
import { PointsSummary } from '@/features/loyalty/components/PointsSummary'
import { OrderListCard } from '@/features/orders/components/OrderListCard'
import { MembershipStatusCard } from '@/features/subscription/components/MembershipStatusCard'
import i18n from '@/i18n'
import { localizedName } from '@/lib/localized'
import { formatUsd } from '@/lib/money'
import type { OrderListItem } from '@/types/account'
import type { CheckoutQuote } from '@/types/shop'
import { renderWithProviders } from './render'
// Synthetic API responses and chat text captured together by M27ScreenIntegrationTest.
import fixture from './m27-screen.json'

afterEach(async () => { await i18n.changeLanguage('en') })

describe.each(['en', 'km'] as const)('M2.7 %s', language => {
  const answers = fixture.answers[language]
  beforeEach(async () => { await i18n.changeLanguage(language) })

  it('shows the same available product and selling price', () => {
    const [product] = fixture.products.content
    const { container } = renderWithProviders(<ProductCard product={product} />)
    const name = localizedName(product, language)
    const price = formatUsd(product.sellPrice)
    expect(screen.getByRole('link', { name })).toBeVisible()
    expect(container).toHaveTextContent(price)
    expect(screen.queryByText(i18n.t('catalog.outOfStock'))).toBeNull()
    expect(answers.products).toContain(name + ' — ' + price + ' / ' + product.unit + ' — ' +
      (language === 'en' ? 'in stock' : 'មានស្តុក'))
  })

  it('lists the same order numbers and statuses as My Orders', () => {
    const orders = fixture.orders.content as OrderListItem[]
    expect(orders.length).toBeGreaterThan(0)
    const lines = answers.orders.split('\n')
    expect(lines).toHaveLength(orders.length)
    for (const order of orders) {
      const { container } = renderWithProviders(<OrderListCard order={order} />)
      const label = i18n.t('status.order.' + order.status)
      expect(container).toHaveTextContent(order.orderNo)
      expect(container).toHaveTextContent(label)
      // The Khmer badge uses a shorter delivered label than the chat sentence.
      const status = language === 'en' ? order.status :
        order.status === 'DELIVERED' ? 'បានដឹកជញ្ជូនដល់គោលដៅ' : label
      expect(lines.find(line => line.includes(order.orderNo))).toContain(status)
    }
  })

  it('matches the points balance and active plan', () => {
    const { points, membership } = fixture
    renderWithProviders(<><PointsSummary points={points} /><MembershipStatusCard membership={membership} /></>)
    expect(points.balance).toBeGreaterThan(0)
    expect(screen.getByText(i18n.t('account.points.count', { count: points.balance }))).toBeVisible()
    expect(answers.points.split(' ').at(-1)).toBe(String(points.balance))
    expect(screen.getByText(i18n.t('account.membership.member'))).toBeVisible()
    expect(screen.getByText(membership.planName, { exact: false })).toBeVisible()
    expect(answers.membership).toContain(membership.planName)
  })

  it('includes the running offer applied at checkout', () => {
    const quote = fixture.quote as CheckoutQuote
    renderWithProviders(<QuoteSummary quote={quote} />)
    const [offer] = quote.promotions
    expect(offer.discountAmount).toBeGreaterThan(0)
    expect(screen.getByText(offer.name, { selector: 'span' })).toBeVisible()
    expect(fixture.promotions.content.map(p => p.name)).toContain(offer.name)
    expect(answers.promotions).toContain(offer.name)
  })

  it('matches the selected dashboard range and the low-stock rows', async () => {
    const from = '2024-01-31', to = '2024-02-01'
    vi.spyOn(api, 'get').mockImplementation(async (url, config) => {
      if (url === '/admin/inventory/low-stock') return { data: fixture.lowStock }
      if (url === '/admin/reports/sales') {
        const params = config?.params as { from: string, to: string } | undefined
        return { data: params?.from === from && params?.to === to ? fixture.sales :
          { deliveredOrders: 0, revenueUsd: 0, buckets: [] } }
      }
      return { data: { content: [], totalPages: 0 } }
    })
    renderWithProviders(<DashboardPage />)
    fireEvent.change(screen.getByLabelText(i18n.t('staff.filters.from')), { target: { value: from } })
    fireEvent.change(screen.getByLabelText(i18n.t('staff.filters.to')), { target: { value: to } })
    fireEvent.click(screen.getByRole('button', { name: i18n.t('dashboard.apply') }))
    const amount = formatUsd(fixture.sales.revenueUsd)
    const count = String(fixture.sales.deliveredOrders)
    expect(await screen.findByText(amount, { selector: 'dd' })).toBeVisible()
    expect(screen.getByText(count, { selector: 'dd' })).toBeVisible()
    expect(answers.sales).toContain(from + ' – ' + to + ' · ' + count + ' ')
    expect(answers.sales).toContain('USD ' + amount.slice(1))
    const table = await screen.findByRole('table', { name: i18n.t('dashboard.stock') })
    expect(fixture.lowStock.content.length).toBeGreaterThan(0)
    for (const row of fixture.lowStock.content.slice(0, 5)) {
      const cells = within(within(table).getByText(row.sku).closest('tr')!).getAllByRole('cell')
      expect(cells[0]).toHaveTextContent(row.name)
      expect(cells[1].textContent).toBe(String(row.quantity))
      expect(cells[2].textContent).toBe(String(row.minStock))
      const separator = language === 'en' ? ' remaining, minimum ' : ' អប្បបរមា '
      expect(answers.lowStock).toContain(row.name + ' (' + row.sku + ') — ' + row.quantity + separator + row.minStock)
    }
  })
})
