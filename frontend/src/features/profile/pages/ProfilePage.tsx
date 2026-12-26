import { MemorySettings } from '@/features/profile/components/MemorySettings'
import { useTranslation } from 'react-i18next'
import { LoadingState } from '@/components/ui'
import { PasswordForm } from '@/features/profile/components/PasswordForm'
import { ProfileForm } from '@/features/profile/components/ProfileForm'
import { useAuthState } from '@/lib/auth'

export function ProfilePage() {
  const { t } = useTranslation()
  const { user } = useAuthState()
  if (!user) return <LoadingState />
  return (
    <section className="space-y-4">
      <h1 className="text-2xl font-semibold">{t('account.profile.title')}</h1>
      <ProfileForm key={user.publicId} me={user} />
      <MemorySettings key={user.publicId + "-memory"} owner={user.publicId} />
      <PasswordForm />
    </section>
  )
}
