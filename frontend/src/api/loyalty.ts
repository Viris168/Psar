import { api } from '@/api/client'
import type { MyPoints, PointTransaction, RedeemResult, Reward, Voucher, VoucherStatus } from '@/types/account'
import type { PageResponse } from '@/types/api'

export async function fetchMyPoints(): Promise<MyPoints> {
  const { data } = await api.get<MyPoints>('/points')
  return data
}

export async function fetchPointTransactions(page: number, size = 20): Promise<PageResponse<PointTransaction>> {
  const { data } = await api.get<PageResponse<PointTransaction>>('/points/transactions', { params: { page, size } })
  return data
}

/** Active rewards, cheapest first (public). */
export async function fetchRewards(page: number, size = 24): Promise<PageResponse<Reward>> {
  const { data } = await api.get<PageResponse<Reward>>('/public/rewards', { params: { page, size } })
  return data
}

/** 409 INSUFFICIENT_POINTS / REWARD_OUT_OF_STOCK. */
export async function redeemReward(rewardPublicId: string): Promise<RedeemResult> {
  const { data } = await api.post<RedeemResult>(`/rewards/${rewardPublicId}/redeem`)
  return data
}

export async function fetchMyVouchers(status: VoucherStatus | undefined, page: number, size = 20): Promise<PageResponse<Voucher>> {
  const { data } = await api.get<PageResponse<Voucher>>('/vouchers', { params: { status, page, size } })
  return data
}
