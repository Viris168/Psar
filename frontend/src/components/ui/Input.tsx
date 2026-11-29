import type { InputHTMLAttributes, SelectHTMLAttributes, TextareaHTMLAttributes } from 'react'
import { cn } from '@/components/ui/cn'

const control = (invalid?: boolean) =>
  cn(
    'w-full rounded-lg border bg-white px-3 text-sm text-gray-900 placeholder:text-gray-400',
    'focus:outline-2 focus:outline-offset-0 focus:outline-emerald-600 disabled:bg-gray-100',
    invalid ? 'border-red-500' : 'border-gray-300',
  )

export function Input({ className, ...props }: InputHTMLAttributes<HTMLInputElement>) {
  return <input className={cn(control(props['aria-invalid'] === true), 'h-10', className)} {...props} />
}

export function Select({ className, ...props }: SelectHTMLAttributes<HTMLSelectElement>) {
  return <select className={cn(control(props['aria-invalid'] === true), 'h-10', className)} {...props} />
}

export function Textarea({ className, ...props }: TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return <textarea className={cn(control(props['aria-invalid'] === true), 'min-h-20 py-2', className)} {...props} />
}
