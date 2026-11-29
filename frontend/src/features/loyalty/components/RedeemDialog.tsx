import { useMutation, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { Link } from 'react-router-dom'
import { redeemReward } from '@/api/loyalty'
import { queryKeys } from '@/api/queryKeys'
import { Button, ConfirmDialog, Dialog } from '@/components/ui'
import { CopyButton } from '@/features/loyalty/components/CopyButton'
import { rewardBenefit } from '@/features/loyalty/rewardBenefit'
import { useDateFormat } from '@/features/profile/format'
import { apiErrorMessage } from '@/lib/apiError'
import { getAuthState, setUser } from '@/lib/auth'
import type { Reward } from '@/types/account'

interface Props {
  reward: Reward
  /** My balance as last loaded (shown only; the backend decides) */
  balance: number | undefined
  onClose: () => void
}

/** Confirm → POST redeem → the new voucher code with "copy". 409 (not enough points, out of stock) stays in the dialog. */
export function RedeemDialog({ reward, balance, onClose }: Props) {
  const { t } = useTranslation()
  const { date } = useDateFormat()
  const queryClient = useQueryClient()

  const redeem = useMutation({
    mutationFn: () => redeemReward(reward.publicId),
    onSuccess: (result) => {
      const { user } = getAuthState()
      if (user) setUser({ ...user, pointsBalance: result.pointsBalance })
      void queryClient.invalidateQueries({ queryKey: queryKeys.points })
      void queryClient.invalidateQueries({ queryKey: queryKeys.vouchers })
      void queryClient.invalidateQueries({ queryKey: queryKeys.rewards })
    },
    onError: () => {
      // stock or balance may have changed under us
      void queryClient.invalidateQueries({ queryKey: queryKeys.rewards })
      void queryClient.invalidateQueries({ queryKey: queryKeys.points })
    },
  })

  if (redeem.isSuccess) {
    const { voucher, pointsBalance } = redeem.data
    return (
      <Dialog
        open
        title={t('account.rewards.redeemedTitle')}
        onClose={onClose}
        footer={
          <>
            <Link to="/account/vouchers" className="inline-flex h-10 items-center justify-center rounded-lg px-4 text-sm font-medium text-gray-700 hover:bg-gray-100">
              {t('account.rewards.myVouchers')}
            </Link>
            <Button onClick={onClose}>{t('account.rewards.done')}</Button>
          </>
        }
      >
        <p>{rewardBenefit(t, voucher)}</p>
        <div className="mt-3 flex items-center justify-between gap-2 rounded-lg border border-dashed border-emerald-400 bg-emerald-50 px-3 py-2">
          <code className="text-lg font-bold tracking-wider">{voucher.code}</code>
          <CopyButton text={voucher.code} />
        </div>
        <p className="mt-2">{t('account.rewards.useAtCheckout', { date: date(voucher.expiresAt) })}</p>
        <p className="mt-1 text-gray-500">{t('account.rewards.newBalance', { count: pointsBalance })}</p>
      </Dialog>
    )
  }

  return (
    <ConfirmDialog
      open
      title={t('account.rewards.confirmTitle', { name: reward.name })}
      confirmLabel={t('account.rewards.confirmButton', { count: reward.pointsCost })}
      pending={redeem.isPending}
      onConfirm={() => redeem.mutate()}
      onCancel={onClose}
    >
      <p>{rewardBenefit(t, reward)}</p>
      {balance !== undefined && <p className="mt-2">{t('account.rewards.youHave', { count: balance })}</p>}
      {redeem.isError && (
        <p role="alert" className="mt-3 rounded-lg bg-red-50 px-3 py-2 text-red-700">
          {apiErrorMessage(redeem.error, t('common.errorGeneric'))}
        </p>
      )}
    </ConfirmDialog>
  )
}
