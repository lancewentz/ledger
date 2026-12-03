import { MutationCache, QueryCache, QueryClient } from '@tanstack/react-query'

import { isApiError } from './api/client'
import { notifyBusinessAccessChanged } from './api/events'

/** A refusal because the business is suspended means the app's list of businesses is stale (DESIGN.md §8.3). */
function onError(error: unknown) {
  if (isApiError(error, 'business-suspended')) notifyBusinessAccessChanged()
}

export function createQueryClient(options: { retry?: boolean } = {}): QueryClient {
  return new QueryClient({
    queryCache: new QueryCache({ onError }),
    mutationCache: new MutationCache({ onError }),
    defaultOptions: {
      queries: {
        staleTime: 30_000,
        refetchOnWindowFocus: false,
        // Client errors (401, 403, 404, 422) won't fix themselves; retry only network and server errors, once.
        retry:
          options.retry === false
            ? false
            : (failureCount, error) =>
                failureCount < 1 && !(isApiError(error) && error.status >= 400 && error.status < 500),
      },
    },
  })
}
