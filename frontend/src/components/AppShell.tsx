import { Link, NavLink, Outlet, useMatch, useNavigate } from 'react-router'

import { useAuth, useSession } from '../features/auth/AuthContext'
import { cx } from './ui'

/** The signed-in frame: header with the current business and a switcher (§8.3), the user's links, and the page. */
export function AppShell() {
  const { user, businesses } = useSession()
  const { signOut } = useAuth()
  const navigate = useNavigate()
  const match = useMatch('/b/:businessId/*')
  const currentId = match?.params.businessId
  const current = businesses.find((b) => String(b.id) === currentId)

  return (
    <div className="min-h-screen">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center gap-x-4 gap-y-2 px-4 py-2.5">
          <Link to="/" className="flex items-center gap-2 font-semibold text-teal-800">
            <img src="/favicon.svg" alt="" className="h-6 w-6" />
            Ledger
          </Link>

          {current && businesses.length > 1 ? (
            // On a phone the switcher gets its own full-width row under the logo and user links.
            <label className="order-last flex w-full items-center gap-2 text-sm sm:order-none sm:w-auto">
              <span className="sr-only">Business</span>
              <select
                value={current.id}
                onChange={(e) => navigate(`/b/${e.target.value}`)}
                className="w-full rounded-md border-0 py-1.5 pr-8 pl-2 text-sm font-medium ring-1 ring-slate-300 focus:ring-2 focus:ring-teal-600 sm:w-auto sm:py-1"
              >
                {businesses.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name}
                  </option>
                ))}
              </select>
            </label>
          ) : (
            current && <span className="text-sm font-medium text-slate-700">{current.name}</span>
          )}

          {user.systemAdmin && (
            <nav className="flex gap-1 text-sm">
              <HeaderLink to="/admin/businesses">Businesses</HeaderLink>
              <HeaderLink to="/admin/users">Users</HeaderLink>
            </nav>
          )}

          <div className="ml-auto flex items-center gap-3 text-sm">
            <Link to="/account" className="max-w-36 truncate text-slate-700 hover:text-teal-800 sm:max-w-none" title={user.email}>
              {user.displayName}
            </Link>
            <button type="button" onClick={() => signOut()} className="text-slate-500 hover:text-slate-800">
              Sign out
            </button>
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-6xl px-4 py-4 sm:py-6">
        <Outlet />
      </main>
    </div>
  )
}

function HeaderLink({ to, children }: { to: string; children: string }) {
  return (
    <NavLink
      to={to}
      className={({ isActive }) =>
        cx('rounded px-2 py-1', isActive ? 'bg-teal-50 text-teal-900' : 'text-slate-600 hover:text-slate-900')
      }
    >
      {children}
    </NavLink>
  )
}
