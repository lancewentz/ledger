// A tiny signal from the query layer to the business layout: some request was refused because the business is
// suspended or no longer reachable, so the layout should re-read the user's businesses (DESIGN.md §8.3).

type Listener = () => void

const listeners = new Set<Listener>()

export function onBusinessAccessChanged(listener: Listener): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function notifyBusinessAccessChanged(): void {
  for (const listener of listeners) listener()
}
