import { useEffect } from 'react'
import { NavLink, Outlet, useParams } from 'react-router'

import { onBusinessAccessChanged } from '../../api/events'
import { NotFoundPage } from '../../components/NotFound'
import { cx } from '../../components/ui'
import { useAuth, useSession } from '../auth/AuthContext'
import { BusinessContext } from './useBusiness'

/**
 * `/b/:businessId/...`: the business comes from the URL (so tabs can work in different businesses) and must be one of
 * the user's businesses. A suspended business shows a notice instead of its screens (§8.3).
 */
export function BusinessLayout() {
  const { businessId } = useParams()
  const { businesses } = useSession()
  const { refresh } = useAuth()

  // A request refused as "business-suspended" means our copy of the businesses is stale: re-read it.
  useEffect(() => onBusinessAccessChanged(() => void refresh().catch(() => undefined)), [refresh])

  const business = businesses.find((b) => String(b.id) === businessId)
  if (!business) return <NotFoundPage message="This business doesn't exist, or you aren't a member of it." />
  if (business.status === 'SUSPENDED') return <SuspendedPage name={business.name} />

  const base = `/b/${business.id}`
  return (
    <BusinessContext value={{ id: business.id, name: business.name, role: business.role, isAdmin: business.role === 'BUSINESS_ADMIN' }}>
      {/*
        Phone: every tab visible in three rows of a 12-column grid, with short labels. Row 1 is the three everyday
        pages (4 columns each), row 2 the three reports, row 3 members and settings (6 columns each). Wider screens:
        one row, full labels, members and settings last.
      */}
      <nav className="mb-4 grid grid-cols-12 gap-1 border-b border-slate-200 pb-2 text-sm sm:-mt-2 sm:mb-6 sm:flex sm:flex-wrap">
        <Tab to={base} end short="Home" span="col-span-4">
          Dashboard
        </Tab>
        <Tab to={`${base}/accounts`} span="col-span-4">
          Accounts
        </Tab>
        <Tab to={`${base}/journal`} span="col-span-4">
          Journal
        </Tab>
        <Tab to={`${base}/reports/trial-balance`} short="Trial bal." span="col-span-4">
          Trial balance
        </Tab>
        <Tab to={`${base}/reports/balance-sheet`} short="Bal. sheet" span="col-span-4">
          Balance sheet
        </Tab>
        <Tab to={`${base}/reports/income-statement`} short="Income" span="col-span-4">
          Income statement
        </Tab>
        <Tab to={`${base}/members`} span="col-span-6">
          Members
        </Tab>
        <Tab to={`${base}/settings`} span="col-span-6">
          Settings
        </Tab>
      </nav>
      <Outlet />
    </BusinessContext>
  )
}

function Tab({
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

export function SuspendedPage({ name }: { name: string }) {
  return (
    <div className="mx-auto max-w-lg py-16 text-center">
      <h1 className="text-xl font-semibold text-slate-900">This business is suspended</h1>
      <p className="mt-2 text-sm text-slate-600">
        {name} has been suspended by a system administrator, so its books can't be opened right now. Contact your
        administrator if you think this is a mistake.
      </p>
    </div>
  )
}
