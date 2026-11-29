import { useMutation, useQueryClient } from '@tanstack/react-query'
import { queryKeys } from '@/api/queryKeys'
import { useToast } from '@/components/ui'
import type { AdminOrderDetail } from '@/types/adminOrders'

/**
 * A staff action on one order. Every action endpoint returns the fresh order (with its timeline), which
 * replaces the cached detail; the list and the drivers' counts refresh too. A refusal (409 / 422) also
 * reloads the order, since someone else may have moved it; the caller shows the message.
 */
export function useOrderAction<TVariables>(publicId: string, action: (variables: TVariables) => Promise<AdminOrderDetail>, successMessage: string) {
  const queryClient = useQueryClient()
  const toast = useToast()
  return useMutation({
    mutationFn: action,
    onSuccess: (order) => {
      queryClient.setQueryData(queryKeys.adminOrder(publicId), order)
      void queryClient.invalidateQueries({ queryKey: queryKeys.adminOrdersAll, predicate: (query) => query.queryKey[2] === 'list' })
      void queryClient.invalidateQueries({ queryKey: queryKeys.drivers })
      toast.success(successMessage)
    },
    onError: () => {
      void queryClient.invalidateQueries({ queryKey: queryKeys.adminOrder(publicId) })
    },
  })
}
