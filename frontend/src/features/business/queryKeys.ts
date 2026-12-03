/**
 * Query keys for business data all start with ['b', businessId], so one invalidation refreshes everything in a
 * business after a change (a posting moves balances, reports and lists at once).
 */
export function businessKey(businessId: number, ...rest: unknown[]): unknown[] {
  return ['b', businessId, ...rest]
}
