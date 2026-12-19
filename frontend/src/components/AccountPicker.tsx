import { useId, useMemo, useRef, useState } from 'react'

import type { AccountSummary } from '../api/types'
import { cx } from './ui'

export const accountLabel = (a: Pick<AccountSummary, 'code' | 'name'>) => `${a.code} · ${a.name}`

/**
 * A searchable account picker (combobox): type part of a code or name, pick with the mouse or arrow keys + Enter.
 * `value` is the account id as a string ('' for none).
 */
export function AccountPicker({
  accounts,
  value,
  onChange,
  invalid,
  id,
  'aria-label': ariaLabel,
  placeholder = 'Search accounts…',
}: {
  accounts: readonly AccountSummary[]
  value: string
  onChange: (accountId: string) => void
  invalid?: boolean
  id?: string
  'aria-label'?: string
  placeholder?: string
}) {
  const selected = accounts.find((a) => String(a.id) === value)
  const [query, setQuery] = useState<string | null>(null) // null = not editing: show the selected label
  const [highlight, setHighlight] = useState(0)
  const listId = useId()
  const typed = useRef(false)

  const open = query !== null
  const matches = useMemo(() => {
    const q = (query ?? '').trim().toLowerCase()
    if (!q) return accounts
    return accounts.filter((a) => a.code.toLowerCase().includes(q) || a.name.toLowerCase().includes(q))
  }, [accounts, query])

  function choose(account: AccountSummary) {
    onChange(String(account.id))
    setQuery(null)
  }

  function close() {
    // Typing the box empty and leaving clears the choice; just tabbing through keeps it.
    if (typed.current && query !== null && query.trim() === '') onChange('')
    typed.current = false
    setQuery(null)
  }

  const active = matches[Math.min(highlight, matches.length - 1)]

  return (
    <div className="relative">
      <input
        id={id}
        role="combobox"
        aria-label={ariaLabel}
        aria-expanded={open}
        aria-controls={listId}
        aria-autocomplete="list"
        aria-activedescendant={open && active ? `${listId}-${active.id}` : undefined}
        aria-invalid={invalid || undefined}
        autoComplete="off"
        placeholder={placeholder}
        value={query ?? (selected ? accountLabel(selected) : '')}
        onFocus={(e) => {
          setQuery('')
          setHighlight(0)
          e.currentTarget.select()
        }}
        onChange={(e) => {
          typed.current = true
          setQuery(e.target.value)
          setHighlight(0)
        }}
        onBlur={close}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') {
            e.preventDefault()
            if (!open) setQuery('')
            setHighlight((h) => Math.min(h + 1, matches.length - 1))
          } else if (e.key === 'ArrowUp') {
            e.preventDefault()
            setHighlight((h) => Math.max(h - 1, 0))
          } else if (e.key === 'Enter' && open) {
            e.preventDefault()
            if (active) choose(active)
          } else if (e.key === 'Escape' && open) {
            e.preventDefault()
            setQuery(null)
          }
        }}
        className={cx(
          'block w-full rounded-md border-0 px-2.5 py-1.5 text-sm ring-1 ring-slate-300 ring-inset focus:ring-2 focus:ring-teal-600',
          invalid && 'ring-red-400',
        )}
      />
      {open && (
        <ul
          id={listId}
          role="listbox"
          className="absolute z-20 mt-1 max-h-60 w-full min-w-64 overflow-auto rounded-md bg-white py-1 text-sm shadow-lg ring-1 ring-slate-200"
        >
          {matches.length === 0 && <li className="px-3 py-1.5 text-slate-500">No matching active account</li>}
          {matches.map((a, i) => (
            <li
              key={a.id}
              id={`${listId}-${a.id}`}
              role="option"
              aria-selected={a === active}
              onMouseDown={(e) => e.preventDefault()}
              onClick={() => choose(a)}
              onMouseEnter={() => setHighlight(i)}
              className={cx('cursor-pointer px-3 py-1.5', a === active ? 'bg-teal-50 text-teal-900' : 'text-slate-800')}
            >
              <span className="font-mono text-xs whitespace-nowrap text-slate-500">{a.code}</span> {a.name}
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}
