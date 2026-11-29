import { api } from '@/api/client'
import type { CustomerPayment, SimulatedPayment } from '@/types/api'

/** My order's payment (QR while PENDING). Subscriptions carry their payment in the subscription response. */
export async function fetchOrderPayment(orderPublicId: string): Promise<CustomerPayment> {
  const { data } = await api.get<CustomerPayment>(`/orders/${orderPublicId}/payment`)
  return data
}

/** Dev / demo only: pretend the QR was paid. The backend returns 404 when simulation is off. */
export async function simulatePayment(paymentPublicId: string): Promise<SimulatedPayment> {
  const { data } = await api.post<SimulatedPayment>(`/payments/${paymentPublicId}/simulate`)
  return data
}
