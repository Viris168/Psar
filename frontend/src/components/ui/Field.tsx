import { cloneElement, isValidElement, useId, type LabelHTMLAttributes, type ReactElement, type ReactNode } from 'react'
import { cn } from '@/components/ui/cn'

export function Label({ className, ...props }: LabelHTMLAttributes<HTMLLabelElement>) {
  return <label className={cn('text-sm font-medium text-gray-800', className)} {...props} />
}

interface FieldProps {
  label: ReactNode
  /** The input / select / textarea; gets id, aria-invalid and aria-describedby */
  children: ReactElement<{ id?: string; 'aria-invalid'?: boolean; 'aria-describedby'?: string }>
  /** Field error, e.g. from parseApiError(error).fieldErrors.email */
  error?: string
  hint?: ReactNode
  className?: string
}

/** Label + control + hint / error, wired for screen readers. */
export function Field({ label, children, error, hint, className }: FieldProps) {
  const id = useId()
  const describedBy = error ? `${id}-error` : hint ? `${id}-hint` : undefined
  const control = isValidElement(children)
    ? cloneElement(children, { id, 'aria-invalid': error ? true : undefined, 'aria-describedby': describedBy })
    : children
  return (
    <div className={cn('flex flex-col gap-1', className)}>
      <Label htmlFor={id}>{label}</Label>
      {control}
      {error ? (
        <p id={`${id}-error`} className="text-sm text-red-600">
          {error}
        </p>
      ) : (
        hint && (
          <p id={`${id}-hint`} className="text-xs text-gray-500">
            {hint}
          </p>
        )
      )}
    </div>
  )
}
