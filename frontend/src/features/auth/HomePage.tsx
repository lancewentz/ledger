import { Link, Navigate } from 'react-router'

import { Badge, Card, PageHeader } from '../../components/ui'
import { roleLabel } from '../../lib/labels'
import { useSession } from './AuthContext'

/** `/`: system admins go to /admin; a user with one business goes straight to it; otherwise a picker (§8.1). */
export function HomePage() {
  const { user, businesses } = useSession()
  if (user.systemAdmin) return <Navigate to="/admin/businesses" replace />
  const only = businesses.length === 1 ? businesses[0] : undefined
  if (only) return <Navigate to={`/b/${only.id}`} replace />

  return (
    <div className="mx-auto max-w-xl">
      <PageHeader title="Choose a business" subtitle={`Signed in as ${user.email}`} />
      {businesses.length === 0 ? (
        <Card className="p-6 text-sm text-slate-600">
          You don't have access to any business right now. Ask a business admin to invite you.
        </Card>
      ) : (
        <Card>
          <ul className="divide-y divide-slate-100">
            {businesses.map((b) => (
              <li key={b.id}>
                <Link
                  to={`/b/${b.id}`}
                  className="flex items-center justify-between gap-3 px-4 py-3 hover:bg-slate-50"
                >
                  <span className="font-medium text-slate-900">{b.name}</span>
                  <span className="flex gap-2">
                    {b.status === 'SUSPENDED' && <Badge tone="red">Suspended</Badge>}
                    <Badge tone={b.role === 'BUSINESS_ADMIN' ? 'teal' : 'slate'}>{roleLabel[b.role]}</Badge>
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        </Card>
      )}
    </div>
  )
}
