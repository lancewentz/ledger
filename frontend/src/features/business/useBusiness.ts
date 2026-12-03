import { createContext, useContext } from 'react'

import type { MembershipRole } from '../../api/types'

export interface CurrentBusiness {
  id: number
  name: string
  role: MembershipRole
  isAdmin: boolean
}

export const BusinessContext = createContext<CurrentBusiness | null>(null)

/** The business of the current `/b/:businessId` page. */
export function useBusiness(): CurrentBusiness {
  const business = useContext(BusinessContext)
  if (!business) throw new Error('useBusiness must be used under BusinessLayout')
  return business
}
