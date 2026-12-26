import { Fragment, useState } from 'react'
import { useTranslation } from 'react-i18next'
import { fetchByDeliveryType, fetchByProvince, fetchLowStock, fetchTopProducts } from '@/api/reports'
import type { ReportRange } from '@/types/reports'
import { RangeFilter } from './RangeFilter'
import { ReportTable } from './ReportTable'
import { Sales } from './Sales'

function monthToDate(): ReportRange {
  const to = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Phnom_Penh' }).format(new Date())
  return { from: to.slice(0, 8) + '01', to }
}

export function DashboardPage() {
  const { t } = useTranslation()
  const [range, setRange] = useState(monthToDate)
  const delivered = t('dashboard.delivered')
  return (
    <div className="mx-auto max-w-7xl space-y-5">
      <h1 className="text-2xl font-bold">{t('dashboard.title')}</h1>
      <RangeFilter range={range} onApply={setRange} />
      <p className="text-sm text-gray-600" aria-live="polite">{t('dashboard.period', { ...range })}</p>
      <Sales range={range} />
      {/* Reset only dated pagination when a new range is applied. */}
      <div className="grid gap-5 xl:grid-cols-2">
        <Fragment key={range.from + range.to}>
          <ReportTable name="products" range={range} load={page => fetchTopProducts(range, page)}
            title={t('dashboard.products')} empty={t('dashboard.noProducts')}
            headers={[t('dashboard.product'), t('dashboard.units')]} rowKey={row => row.productId}
            cells={(row, index) => [<span key="product"><span className="mr-2 text-gray-500">{index + 1}.</span>{row.name}</span>, row.unitsSold]} />
          <ReportTable name="province" range={range} load={page => fetchByProvince(range, page)}
            title={t('dashboard.byProvince')} empty={t('dashboard.noSales')}
            headers={[t('dashboard.province'), delivered]} rowKey={row => row.province}
            cells={row => [row.province, row.deliveredOrders]} />
          <ReportTable name="delivery" range={range} load={page => fetchByDeliveryType(range, page)}
            title={t('dashboard.byDelivery')} empty={t('dashboard.noSales')}
            headers={[t('staff.filters.deliveryType'), delivered]} rowKey={row => row.deliveryType}
            cells={row => [t('account.deliveryType.' + row.deliveryType), row.deliveredOrders]} />
        </Fragment>
        <ReportTable name="stock" load={fetchLowStock}
          title={t('dashboard.stock')} empty={t('dashboard.noStock')}
          headers={[t('dashboard.product'), t('dashboard.quantity'), t('dashboard.minimum')]} rowKey={row => row.publicId}
          cells={row => [<span key="product">{row.name}<span className="block text-xs text-gray-500">{row.sku}</span></span>,
            <strong key="quantity" className="text-amber-800">{row.quantity}</strong>, row.minStock]} />
      </div>
    </div>
  )
}
