import type { TFunction } from 'i18next'
import { formatUsd } from '@/lib/money'
import type { RewardProduct, RewardType } from '@/types/account'

/** What a reward / voucher gives, in words: "$2.00 off", "Free: Jasmine rice 5 kg", "Free delivery". */
export function rewardBenefit(
  t: TFunction,
  reward: { rewardType: RewardType; discountAmount: number | null; product: RewardProduct | null },
): string {
  switch (reward.rewardType) {
    case 'DISCOUNT_VOUCHER':
      return t('account.rewards.benefit.DISCOUNT_VOUCHER', { amount: formatUsd(reward.discountAmount ?? 0) })
    case 'FREE_PRODUCT':
      return t('account.rewards.benefit.FREE_PRODUCT', { product: reward.product?.name ?? '' })
    case 'FREE_DELIVERY':
      return t('account.rewards.benefit.FREE_DELIVERY')
  }
}
