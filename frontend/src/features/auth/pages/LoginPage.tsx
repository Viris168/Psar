import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Button } from '@/components/ui/Button'
import { Card } from '@/components/ui/Card'
import { Field } from '@/components/ui/Field'
import { Input } from '@/components/ui/Input'
import { useAuth } from '@/hooks/useAuth'
import { parseApiError, type ApiError } from '@/lib/apiError'
import { isStaff } from '@/lib/auth'
import { safeNext } from '@/lib/safeRedirect'

export function LoginPage() {
  const { t } = useTranslation()
  const { login } = useAuth()
  const navigate = useNavigate()
  const [params] = useSearchParams()
  const next = safeNext(params.get('next'))
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [pending, setPending] = useState(false)
  const [error, setError] = useState<ApiError | null>(null)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setPending(true)
    setError(null)
    try {
      const me = await login({ email: email.trim(), password })
      // Staff land on their orders unless they were heading to an admin page.
      const target = isStaff(me.role) ? (next?.startsWith('/admin') ? next : '/admin/orders') : (next ?? '/')
      navigate(target, { replace: true })
    } catch (caught) {
      setError(parseApiError(caught))
      setPending(false)
    }
  }

  return (
    <Card className="mx-auto w-full max-w-sm">
      <h1 className="text-xl font-semibold">{t('auth.loginTitle')}</h1>
      {next && <p className="mt-1 text-sm text-gray-600">{t('auth.loginToContinue')}</p>}
      <form onSubmit={(event) => void submit(event)} className="mt-5 flex flex-col gap-4" noValidate>
        <Field label={t('auth.email')} error={error?.fieldErrors.email}>
          <Input type="email" autoComplete="email" required value={email} onChange={(event) => setEmail(event.target.value)} />
        </Field>
        <Field label={t('auth.password')} error={error?.fieldErrors.password}>
          <Input type="password" autoComplete="current-password" required value={password} onChange={(event) => setPassword(event.target.value)} />
        </Field>
        {error && Object.keys(error.fieldErrors).length === 0 && (
          <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700">
            {error.message ?? t('common.errorGeneric')}
          </p>
        )}
        <Button type="submit" loading={pending}>
          {t('auth.loginButton')}
        </Button>
      </form>
      <p className="mt-4 text-center text-sm text-gray-600">
        {t('auth.noAccount')}{' '}
        <Link to={next ? `/register?next=${encodeURIComponent(next)}` : '/register'} className="font-medium text-emerald-700 hover:underline">
          {t('auth.registerLink')}
        </Link>
      </p>
    </Card>
  )
}
