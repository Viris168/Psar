import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useTranslation } from 'react-i18next'
import { addFavorite, fetchFavorites, removeFavorite } from '@/api/favorites'
import { queryKeys } from '@/api/queryKeys'
import { useToast } from '@/components/ui'
import { apiErrorMessage } from '@/lib/apiError'
import { useAuthState } from '@/lib/auth'
import type { ProductCard } from '@/types/api'

/** The customer's favorites (empty and not fetched for anyone else) and a toggle that updates the hearts at once. */
export function useFavorites() {
  const { t } = useTranslation()
  const toast = useToast()
  const queryClient = useQueryClient()
  const { user } = useAuthState()
  const enabled = user?.role === 'CUSTOMER'
  const favorites = useQuery({ queryKey: queryKeys.favorites, queryFn: fetchFavorites, enabled })
  const saved = new Set((favorites.data ?? []).map((product) => product.publicId))

  const toggle = useMutation({
    mutationFn: ({ product, save }: { product: ProductCard; save: boolean }) =>
      save ? addFavorite(product.publicId) : removeFavorite(product.publicId),
    onMutate: async ({ product, save }) => {
      await queryClient.cancelQueries({ queryKey: queryKeys.favorites })
      const before = queryClient.getQueryData<ProductCard[]>(queryKeys.favorites)
      queryClient.setQueryData<ProductCard[]>(queryKeys.favorites, (list = []) =>
        save ? [product, ...list.filter((p) => p.publicId !== product.publicId)] : list.filter((p) => p.publicId !== product.publicId),
      )
      return { before }
    },
    onSuccess: (_, { save }) => toast.success(t(save ? 'favorites.added' : 'favorites.removed')),
    onError: (error, _, context) => {
      queryClient.setQueryData(queryKeys.favorites, context?.before)
      toast.error(apiErrorMessage(error, t('favorites.failed')))
    },
    onSettled: () => queryClient.invalidateQueries({ queryKey: queryKeys.favorites }),
  })

  return {
    favorites,
    isSaved: (publicId: string) => saved.has(publicId),
    toggle: (product: ProductCard) => toggle.mutate({ product, save: !saved.has(product.publicId) }),
  }
}
