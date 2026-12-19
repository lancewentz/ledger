import type { ReactNode } from 'react'
import { NavLink } from 'react-router'

import { cx } from './ui'

/**
 * The row of section tabs under the header: the business pages (BusinessLayout) and the system admin pages
 * (AdminLayout) use the same look. Phone: a 12-column grid, each tab saying how many columns it takes; wider
 * screens: one row.
 */
export function TabBar({ label, children }: { label: string; children: ReactNode }) {
  return (
    <nav
      aria-label={label}
      className="mb-4 grid grid-cols-12 gap-1 border-b border-slate-200 pb-2 text-sm sm:-mt-2 sm:mb-6 sm:flex sm:flex-wrap"
    >
      {children}
    </nav>
  )
}

export function Tab({
  to,
  end,
  short,
  span,
  children,
}: {
  to: string
  end?: boolean
  /** Label on a phone, when the full one is too long. */
  short?: string
  /** Grid columns on a phone. */
  span: string
  children: string
}) {
  return (
    <NavLink
      to={to}
      end={end}
      title={children}
      className={({ isActive }) =>
        cx(
          span,
          'rounded-md px-1 py-1.5 text-center font-medium whitespace-nowrap sm:px-2.5',
          isActive ? 'bg-teal-700 text-white' : 'bg-slate-100 text-slate-600 hover:text-slate-900 sm:bg-transparent sm:hover:bg-slate-100',
        )
      }
    >
      {short ? (
        <>
          <span className="sm:hidden">{short}</span>
          <span className="hidden sm:inline">{children}</span>
        </>
      ) : (
        children
      )}
    </NavLink>
  )
}
