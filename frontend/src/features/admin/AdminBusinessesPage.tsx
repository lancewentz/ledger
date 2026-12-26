import { zodResolver } from '@hookform/resolvers/zod'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { adminApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import {
  Badge,
  Button,
  Card,
  Dialog,
  Empty,
  Input,
  Loading,
  PageHeader,
  Pagination,
  Select,
  Table,
  td,
  tdRight,
  TextField,
  th,
  thRight,
} from '../../components/ui'
import { formatInstant } from '../../lib/dates'
import { businessStatusLabel } from '../../lib/labels'

/** `/admin/businesses`: every business (no accounting data), search, and onboarding (§7.6). */
export function AdminBusinessesPage() {
  const [params, setParams] = useSearchParams()
  const [onboarding, setOnboarding] = useState(false)
  const [q, setQ] = useState(params.get('q') ?? '')
  const filter = {
    q: params.get('q') ?? undefined,
    status: params.get('status') ?? undefined,
    page: Number(params.get('page') ?? 0),
    size: 20,
  }
  const businesses = useQuery({
    queryKey: ['admin', 'businesses', filter],
    queryFn: () => adminApi.businesses(filter),
    placeholderData: keepPreviousData,
  })

  function update(changes: Record<string, string>) {
    const next = new URLSearchParams(params)
    for (const [k, v] of Object.entries(changes)) {
      if (v) next.set(k, v)
      else next.delete(k)
    }
    if (!('page' in changes)) next.delete('page')
    setParams(next)
  }

  return (
    <div>
      <PageHeader
        title="Businesses"
        actions={
          <Button variant="primary" onClick={() => setOnboarding(true)}>
            Onboard business
          </Button>
        }
      />
      <form
        className="mb-4 flex flex-wrap items-center gap-3"
        onSubmit={(e) => {
          e.preventDefault()
          update({ q: q.trim() })
        }}
      >
        {/* Inputs are full width, so the wrappers set the sizes: search box with its button, then the filter. */}
        <div className="flex w-full gap-2 sm:w-auto">
          <div className="flex-1 sm:w-72 sm:flex-none">
            <Input aria-label="Search businesses" placeholder="Search by name" value={q} onChange={(e) => setQ(e.target.value)} />
          </div>
          <Button type="submit">Search</Button>
        </div>
        <div className="w-40">
          <Select aria-label="Status" value={filter.status ?? ''} onChange={(e) => update({ status: e.target.value })}>
            <option value="">Any status</option>
            <option value="ACTIVE">Active</option>
            <option value="SUSPENDED">Suspended</option>
          </Select>
        </div>
      </form>
      <Card>
        {businesses.isPending ? (
          <Loading />
        ) : businesses.isError ? (
          <div className="p-3">
            <ErrorNotice error={businesses.error} />
          </div>
        ) : businesses.data.content.length === 0 ? (
          <Empty>No businesses found.</Empty>
        ) : (
          <>
            <Table>
              <thead>
                <tr>
                  <th className={th}>Name</th>
                  <th className={th}>Status</th>
                  <th className={thRight}>Members</th>
                  <th className={th}>Created</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-slate-100">
                {businesses.data.content.map((b) => (
                  <tr key={b.id} className="hover:bg-slate-50">
                    <td className={td}>
                      <Link to={`/admin/businesses/${b.id}`} className="font-medium text-teal-700 hover:underline">
                        {b.name}
                      </Link>
                    </td>
                    <td className={td}>
                      <Badge tone={b.status === 'ACTIVE' ? 'green' : 'red'}>{businessStatusLabel[b.status]}</Badge>
                    </td>
                    <td className={tdRight}>{b.memberCount}</td>
                    <td className={`${td} text-slate-500`}>{formatInstant(b.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </Table>
            <Pagination
              page={businesses.data.page}
              totalPages={businesses.data.totalPages}
              totalElements={businesses.data.totalElements}
              onPage={(p) => update({ page: String(p) })}
            />
          </>
        )}
      </Card>
      <Dialog open={onboarding} onClose={() => setOnboarding(false)} title="Onboard a business">
        <OnboardForm onDone={() => setOnboarding(false)} />
      </Dialog>
    </div>
  )
}

const onboardSchema = z.object({
  name: z.string().trim().min(1, 'Enter the business name.').max(100, 'At most 100 characters.'),
  adminEmail: z.email('Enter a valid email address.').max(254, 'At most 254 characters.'),
  adminName: z.string().trim().min(1, "Enter the admin's name.").max(100, 'At most 100 characters.'),
  starterChart: z.boolean(),
})
type OnboardValues = z.infer<typeof onboardSchema>

function OnboardForm({ onDone }: { onDone: () => void }) {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { register, handleSubmit, formState, setError } = useForm<OnboardValues>({
    resolver: zodResolver(onboardSchema),
    defaultValues: { name: '', adminEmail: '', adminName: '', starterChart: true },
  })
  const onboard = useMutation({
    mutationFn: (v: OnboardValues) =>
      adminApi.onboard({
        name: v.name.trim(),
        admin: { email: v.adminEmail.trim(), displayName: v.adminName.trim() },
        starterChart: v.starterChart,
      }),
    onSuccess: async (b) => {
      await queryClient.invalidateQueries({ queryKey: ['admin'] })
      onDone()
      navigate(`/admin/businesses/${b.id}`, { state: { onboarded: true } })
    },
    onError: (error) => {
      if (!isApiError(error, 400)) return
      const fieldOf: Record<string, keyof OnboardValues> = {
        name: 'name',
        'admin.email': 'adminEmail',
        'admin.displayName': 'adminName',
      }
      for (const fe of error.fieldErrors) {
        const field = fieldOf[fe.field]
        if (field) setError(field, { type: 'server', message: fe.message })
      }
    },
  })
  return (
    <form onSubmit={handleSubmit((v) => onboard.mutate(v))} className="space-y-4" noValidate>
      <p className="text-sm text-slate-600">
        The first business admin gets an email to set a password (or a notification if they already use Ledger).
      </p>
      {!isApiError(onboard.error, 400) && <ErrorNotice error={onboard.error} />}
      <TextField label="Business name" autoFocus error={formState.errors.name?.message} {...register('name')} />
      <TextField label="Admin email" type="email" error={formState.errors.adminEmail?.message} {...register('adminEmail')} />
      <TextField label="Admin name" error={formState.errors.adminName?.message} {...register('adminName')} />
      <label className="flex items-start gap-2 text-sm text-slate-700">
        <input type="checkbox" className="mt-0.5" {...register('starterChart')} />
        <span>
          Start with a standard chart of accounts
          <span className="block text-xs text-slate-500">
            14 common accounts such as Cash, Accounts Receivable, Sales Revenue and Rent Expense. The business can change
            them later.
          </span>
        </span>
      </label>
      <div className="flex justify-end gap-2">
        <Button onClick={onDone}>Cancel</Button>
        <Button type="submit" variant="primary" busy={onboard.isPending}>
          Onboard
        </Button>
      </div>
    </form>
  )
}
