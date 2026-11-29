import { useTranslation } from 'react-i18next'
import { Badge, Button, Card } from '@/components/ui'
import { rewardBenefit } from '@/features/loyalty/rewardBenefit'
import type { Reward } from '@/types/account'

export function RewardCard({ reward, onRedeem }: { reward: Reward; onRedeem: (reward: Reward) => void }) {
  const { t } = useTranslation()
  return (
    <Card className="flex flex-col gap-3">
      {reward.imageUrl && <img src={reward.imageUrl} alt={reward.name} className="aspect-video w-full rounded-lg object-cover" loading="lazy" />}
      <div className="flex-1 space-y-1">
        <h2 className="font-semibold">{reward.name}</h2>
        <p className="text-sm text-emerald-800">{rewardBenefit(t, reward)}</p>
        {reward.description && <p className="text-sm text-gray-600">{reward.description}</p>}
        <p className="text-xs text-gray-500">{t('account.rewards.validDays', { count: reward.voucherValidDays })}</p>
      </div>
      <div className="flex items-center justify-between gap-2">
        <span className="font-bold">{t('account.points.count', { count: reward.pointsCost })}</span>
        {reward.inStock ? <Badge tone="gray">{t('account.rewards.left', { count: reward.stock })}</Badge> : <Badge tone="red">{t('account.rewards.outOfStock')}</Badge>}
      </div>
      <Button onClick={() => onRedeem(reward)} disabled={!reward.inStock}>
        {t('account.rewards.redeem')}
      </Button>
    </Card>
  )
}
