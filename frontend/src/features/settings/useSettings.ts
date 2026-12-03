import { useQuery } from '@tanstack/react-query'

import { settingsApi } from '../../api/endpoints'
import { businessKey } from '../business/queryKeys'

/** The business's year-end settings (fiscal year, Retained Earnings account, lock date), shared by several pages. */
export function useSettings(businessId: number) {
  return useQuery({
    queryKey: businessKey(businessId, 'settings'),
    queryFn: () => settingsApi.get(businessId),
  })
}
