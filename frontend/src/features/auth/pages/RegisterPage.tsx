import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { Field } from '@/components/ui/Field'
import { Input } from '@/components/ui/Input'
import { useAuth } from '@/hooks/useAuth'
import { parseApiError, type ApiError } from '@/lib/apiError'
import { safeNext } from '@/lib/safeRedirect'

/** Creates a customer account (the backend logs it in straight away). */
export function RegisterPage() {
  const { t } = useTranslation()
  const { register } = useAuth()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const next = safeNext(params.get('next'))
  const [fullName, setFullName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setPending(true)
    setError(null)
    try {
      await register({ fullName: fullName.trim(), email: email.trim(), password })
      navigate(next ?? '/', { replace: true })
    } catch (caught) {
      setError(parseApiError(caught))
      setPending(false)
    }
  }

  return (
    <Card className="mx-auto w-full max-w-sm">
      <h1 className="text-xl font-semibold">{t('auth.registerTitle')}</h1>
      <form onSubmit={(event) => void submit(event)} className="mt-5 flex flex-col gap-4" noValidate>
        <Field label={t('auth.fullName')} error={error?.fieldErrors.fullName}>
          <Input autoComplete="name" required maxLength={100} value={fullName} onChange={(event) => setFullName(event.target.value)} />
        </Field>
        <Field label={t('auth.email')} error={error?.fieldErrors.email}>
          <Input type="email" autoComplete="email" required maxLength={150} value={email} onChange={(event) => setEmail(event.target.value)} />
        </Field>
        <Field label={t('auth.password')} error={error?.fieldErrors.password} hint={t('auth.passwordHint')}>
          <Input type="password" autoComplete="new-password" required minLength={8} maxLength={72} value={password} onChange={(event) => setPassword(event.target.value)} />
        </Field>
        {error && Object.keys(error.fieldErrors).length === 0 && (
          <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
            {error.message ?? t('common.errorGeneric')}
          </p>
        )}
        <Button type="submit" loading={pending}>
          {t('auth.registerButton')}
        </Button>
      </form>
      <p className="mt-4 text-center text-sm text-gray-600">
        {t('auth.haveAccount')}{' '}
        <Link to={next ? `/login?next=${encodeURIComponent(next)}` : '/login'} className="font-medium text-emerald-700 hover:underline">
          {t('auth.loginLink')}
        </Link>
      </p>
    </Card>
  )
}
