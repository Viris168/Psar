import { api } from '@/api/client'
import type { MySubscription, Subscription, SubscriptionListItem, SubscriptionPlan } from '@/types/account'
import type { PageResponse } from '@/types/api'

export async function fetchPlans(): Promise<SubscriptionPlan[]> {
  const { data } = await api.get<SubscriptionPlan[]>('/public/subscription-plans')
  return data
}

/** Am I a member now, and my unpaid purchase (with its QR), if any. */
export async function fetchMySubscription(): Promise<MySubscription> {
  const { data } = await api.get<MySubscription>('/subscriptions/me')
  return data
}

export async function fetchSubscriptions(page: number, size = 10): Promise<PageResponse<SubscriptionListItem>> {
  const { data } = await api.get<PageResponse<SubscriptionListItem>>('/subscriptions', { params: { page, size } })
  return data
}

export async function fetchSubscription(publicId: string): Promise<Subscription> {
  const { data } = await api.get<Subscription>(`/subscriptions/${publicId}`)
  return data
}

/** 409 SUBSCRIPTION_PENDING when one is already waiting; 422 PLAN_INACTIVE. */
export async function buySubscription(planPublicId: string): Promise<Subscription> {
  const { data } = await api.post<Subscription>('/subscriptions', { planId: planPublicId })
  return data
}

/** Only an unpaid purchase (409 SUBSCRIPTION_NOT_CANCELLABLE once paid). */
export async function cancelSubscription(publicId: string): Promise<Subscription> {
  const { data } = await api.post<Subscription>(`/subscriptions/${publicId}/cancel`)
  return data
}
