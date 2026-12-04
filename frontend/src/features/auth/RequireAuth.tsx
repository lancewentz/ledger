import { Navigate, Outlet, useLocation } from 'react-router'

import { NotFoundPage } from '../../components/NotFound'
import { Loading } from '../../components/ui'
import { useAuth } from './AuthContext'

/**
 * Routes below need a signed-in user; anyone else goes to /login and comes back afterwards. After a deliberate
 * sign-out the page is not remembered: the next person to sign in may be someone else, with other access.
 */
export function RequireAuth() {
  const { state } = useAuth()
  const location = useLocation()
  if (state.status === 'loading') {
    return (
      <div className="flex justify-center">
        <Loading />
      </div>
    )
  }
  if (state.status === 'anonymous') {
    const path = location.pathname + location.search
    const from = path === '/' || state.ended === 'logout' ? undefined : path
    return <Navigate to="/login" replace state={{ from, forUser: state.userId, ended: state.ended }} />
  }
  return <Outlet />
}

/** /admin is only for system admins; the server enforces it too (403). */
export function RequireSystemAdmin() {
  const { state } = useAuth()
  if (state.status !== 'authenticated' || !state.user.systemAdmin) return <NotFoundPage />
  return <Outlet />
}
