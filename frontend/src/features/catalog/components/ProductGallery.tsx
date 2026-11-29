import { useState } from 'react'
import { useTranslation } from 'react-i18next'
import { cn } from '@/components/ui/cn'
import type { ProductDetail } from '@/types/shop'

/** Main image (or a letter placeholder) and thumbnails to switch between images. */
export function ProductGallery({ images, name }: { images: ProductDetail['images']; name: string }) {
  const { t } = useTranslation()
  const ordered = [...images].sort((a, b) => Number(b.main) - Number(a.main))
  const [selected, setSelected] = useState(0)
  const current = ordered[Math.min(selected, ordered.length - 1)]

  return (
    <div className="space-y-3">
      <div className="aspect-square overflow-hidden rounded-2xl border border-gray-200 bg-emerald-50">
        {current ? (
          <img src={current.url} alt={name} className="h-full w-full object-cover" />
        ) : (
          <div role="img" aria-label={t('shop.noImage')} className="flex h-full items-center justify-center text-8xl font-bold text-emerald-200">
            {name.charAt(0)}
          </div>
        )}
      </div>
      {ordered.length > 1 && (
        <div className="flex gap-2 overflow-x-auto">
          {ordered.map((image, index) => (
            <button
              key={image.url}
              type="button"
              onClick={() => setSelected(index)}
              aria-label={t('shop.showImage', { n: index + 1 })}
              aria-pressed={index === selected}
              className={cn('h-16 w-16 shrink-0 overflow-hidden rounded-lg border-2 focus-visible:outline-2 focus-visible:outline-emerald-600', index === selected ? 'border-emerald-700' : 'border-transparent')}
            >
              <img src={image.url} alt="" className="h-full w-full object-cover" />
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
