import { useQuery } from '@tanstack/react-query'
import { fetchDeliveryCompanies } from '@/api/deliveryCompanies'
import { queryKeys } from '@/api/queryKeys'
import type { Address } from '@/types/shop'

/** Courier names by public id, loaded only when one of the addresses is PROVINCE. */
export function useAddressCompanyNames(addresses: Address[] | undefined): Map<string, string> {
  const needed = addresses?.some((address) => address.deliveryType === 'PROVINCE') ?? false
  const companies = useQuery({ queryKey: queryKeys.deliveryCompanies, queryFn: fetchDeliveryCompanies, enabled: needed })
  return new Map((companies.data ?? []).map((company) => [company.publicId, company.name]))
}
