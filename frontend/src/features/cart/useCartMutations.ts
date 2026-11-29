import { useMutation, useQueryClient } from '@tanstack/react-query'
import { addCartItem, clearCart, removeCartItem, updateCartItem } from '@/api/cart'
import { queryKeys } from '@/api/queryKeys'
import type { Cart } from '@/types/api'

/**
 * Cart writes. Each returns the cart the API priced; it replaces the cached cart (header count updates) and any
 * checkout quote is refetched.
 */
export function useCartMutations() {
  const queryClient = useQueryClient()
  const onCart = (cart: Cart) => {
    queryClient.setQueryData(queryKeys.cart, cart)
    void queryClient.invalidateQueries({ queryKey: queryKeys.quotes })
  }
  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: queryKeys.cart })
    void queryClient.invalidateQueries({ queryKey: queryKeys.quotes })
  }

  const add = useMutation({
    mutationFn: ({ productPublicId, quantity }: { productPublicId: string; quantity: number }) => addCartItem(productPublicId, quantity),
    onSuccess: onCart,
  })
  const update = useMutation({
    mutationFn: ({ productPublicId, quantity }: { productPublicId: string; quantity: number }) => updateCartItem(productPublicId, quantity),
    onSuccess: onCart,
    onError: refresh,
  })
  const remove = useMutation({
    mutationFn: (productPublicId: string) => removeCartItem(productPublicId),
    onSuccess: onCart,
    onError: refresh,
  })
  const clear = useMutation({ mutationFn: clearCart, onSettled: refresh })

  return { add, update, remove, clear }
}
