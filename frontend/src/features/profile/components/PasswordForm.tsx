import { useMutation } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { changePassword } from '@/api/account'
import { Button, Card, Field, Input, useToast } from '@/components/ui'
import { parseApiError } from '@/lib/apiError'
import { saveTokens } from '@/lib/auth'

const MIN_LENGTH = 8

/** Changing the password logs out other devices; this one keeps going with the new tokens the backend returns. */
export function PasswordForm() {
  const { t } = useTranslation()
  const toast = useToast()
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [localError, setLocalError] = useState<string | null>(null)

  const change = useMutation({
    mutationFn: () => changePassword({ currentPassword, newPassword }),
    onSuccess: (tokens) => {
      saveTokens(tokens)
      setCurrentPassword('')
      setNewPassword('')
      setConfirm('')
      toast.success(t('account.password.changed'))
    },
  })

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (newPassword.length < MIN_LENGTH) return setLocalError(t('account.password.tooShort'))
    if (newPassword !== confirm) return setLocalError(t('account.password.mismatch'))
    setLocalError(null)
    change.mutate()
  }

  const errors = change.isError ? parseApiError(change.error) : null
  return (
    <Card>
      <h2 className="font-semibold">{t('account.password.title')}</h2>
      <p className="mt-1 text-sm text-gray-600">{t('account.password.warning')}</p>
      <form onSubmit={submit} className="mt-4 grid gap-4 sm:max-w-sm" noValidate>
        <Field label={t('account.password.current')} error={errors?.fieldErrors.currentPassword}>
          <Input type="password" autoComplete="current-password" required value={currentPassword} onChange={(event) => setCurrentPassword(event.target.value)} />
        </Field>
        <Field label={t('account.password.new')} hint={t('auth.passwordHint')} error={errors?.fieldErrors.newPassword}>
          <Input type="password" autoComplete="new-password" required minLength={MIN_LENGTH} maxLength={72} value={newPassword} onChange={(event) => setNewPassword(event.target.value)} />
        </Field>
        <Field label={t('account.password.confirm')}>
          <Input type="password" autoComplete="new-password" required value={confirm} onChange={(event) => setConfirm(event.target.value)} />
        </Field>
        {(localError || (errors && Object.keys(errors.fieldErrors).length === 0)) && (
          <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
            {localError ?? errors?.message ?? t('common.errorGeneric')}
          </p>
        )}
        <div>
          <Button type="submit" loading={change.isPending} disabled={!currentPassword || !newPassword}>
            {t('account.password.submit')}
          </Button>
        </div>
      </form>
    </Card>
  )
}
