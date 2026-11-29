import type { HTMLAttributes } from 'react'
import { cn } from '@/components/ui/cn'

export function Card({ className, ...props }: HTMLAttributes<HTMLDivElement>) {
  return <div className={cn('rounded-xl border border-gray-200 bg-white p-4 shadow-sm sm:p-6', className)} {...props} />
}
