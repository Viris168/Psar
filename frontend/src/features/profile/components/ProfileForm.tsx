import { useMutation } from '@tanstack/react-query'
import { useState, type FormEvent } from 'react'
import { useTranslation } from 'react-i18next'
import { updateProfile } from '@/api/account'
import { Button, Card, Field, Input, Select, useToast } from '@/components/ui'
import { setLanguage } from '@/i18n'
import { parseApiError } from '@/lib/apiError'
import { setUser } from '@/lib/auth'
import type { UpdateProfileRequest } from '@/types/account'
import type { Gender, Language, Me } from '@/types/api'

const GENDERS: Gender[] = ['MALE', 'FEMALE', 'OTHER']

interface FormState {
  fullName: string
  fullNameKh: string
  gender: Gender | ''
  dateOfBirth: string
  phone: string
  telegramChatId: string
  language: Language
}

function fromMe(me: Me): FormState {
  return {
    fullName: me.fullName,
    fullNameKh: me.fullNameKh ?? '',
    gender: me.gender ?? '',
    dateOfBirth: me.dateOfBirth ?? '',
    phone: me.phone ?? '',
    telegramChatId: me.telegramChatId ?? '',
    language: me.language,
  }
}

const orNull = (value: string) => value.trim() || null

/** Name (EN / KH), gender, birthday, phone, language (switches the UI too), Telegram chat id. */
export function ProfileForm({ me }: { me: Me }) {
  const { t } = useTranslation()
  const toast = useToast()
  const [form, setForm] = useState<FormState>(() => fromMe(me))
  const set = <K extends keyof FormState>(key: K, value: FormState[K]) => setForm((current) => ({ ...current, [key]: value }))

  const save = useMutation({
    mutationFn: () => {
      const request: UpdateProfileRequest = {
        fullName: form.fullName.trim(),
        fullNameKh: orNull(form.fullNameKh),
        gender: form.gender || null,
        dateOfBirth: form.dateOfBirth || null,
        phone: orNull(form.phone),
        avatarUrl: me.avatarUrl,
        telegramChatId: orNull(form.telegramChatId),
        language: form.language,
      }
      return updateProfile(request)
    },
    onSuccess: (updated) => {
      setUser(updated)
      setForm(fromMe(updated))
      setLanguage(updated.language === 'KM' ? 'km' : 'en')
      toast.success(t('account.profile.saved'))
    },
  })

  const errors = save.isError ? parseApiError(save.error) : null
  const submit = (event: FormEvent) => {
    event.preventDefault()
    save.mutate()
  }

  return (
    <Card>
      <h2 className="font-semibold">{t('account.profile.details')}</h2>
      <p className="mt-1 text-sm text-gray-500">{me.email}</p>
      <form onSubmit={submit} className="mt-4 grid gap-4 sm:grid-cols-2" noValidate>
        <Field label={t('account.profile.fullName')} error={errors?.fieldErrors.fullName}>
          <Input required maxLength={100} autoComplete="name" value={form.fullName} onChange={(event) => set('fullName', event.target.value)} />
        </Field>
        <Field label={t('account.profile.fullNameKh')} error={errors?.fieldErrors.fullNameKh}>
          <Input lang="km" maxLength={100} value={form.fullNameKh} onChange={(event) => set('fullNameKh', event.target.value)} />
        </Field>
        <Field label={t('account.profile.gender')} error={errors?.fieldErrors.gender}>
          <Select value={form.gender} onChange={(event) => set('gender', event.target.value as Gender | '')}>
            <option value="">{t('account.profile.genderNone')}</option>
            {GENDERS.map((gender) => (
              <option key={gender} value={gender}>
                {t(`account.profile.genders.${gender}`)}
              </option>
            ))}
          </Select>
        </Field>
        <Field label={t('account.profile.dateOfBirth')} error={errors?.fieldErrors.dateOfBirth}>
          <Input type="date" autoComplete="bday" value={form.dateOfBirth} onChange={(event) => set('dateOfBirth', event.target.value)} />
        </Field>
        <Field label={t('account.profile.phone')} error={errors?.fieldErrors.phone}>
          <Input type="tel" maxLength={30} autoComplete="tel" value={form.phone} onChange={(event) => set('phone', event.target.value)} />
        </Field>
        <Field label={t('account.profile.language')} error={errors?.fieldErrors.language}>
          <Select value={form.language} onChange={(event) => set('language', event.target.value as Language)}>
            <option value="EN">English</option>
            <option value="KM" lang="km">ខ្មែរ</option>
          </Select>
        </Field>
        <Field label={t('account.profile.telegram')} hint={t('account.profile.telegramHint')} error={errors?.fieldErrors.telegramChatId} className="sm:col-span-2">
          <Input inputMode="numeric" maxLength={50} value={form.telegramChatId} onChange={(event) => set('telegramChatId', event.target.value)} />
        </Field>
        {errors && Object.keys(errors.fieldErrors).length === 0 && (
          <p role="alert" className="rounded-lg bg-red-50 px-3 py-2 text-sm text-red-700 sm:col-span-2">
            {errors.message ?? t('common.errorGeneric')}
          </p>
        )}
        <div className="sm:col-span-2">
          <Button type="submit" loading={save.isPending}>
            {t('account.profile.save')}
          </Button>
        </div>
      </form>
    </Card>
  )
}
