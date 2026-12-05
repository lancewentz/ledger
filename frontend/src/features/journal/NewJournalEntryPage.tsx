import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'

import { accountsApi, journalApi } from '../../api/endpoints'
import type { JournalEntryRequest } from '../../api/types'
import { ErrorNotice } from '../../components/errors'
import { ButtonLink, Loading, PageHeader } from '../../components/ui'
import { today } from '../../lib/dates'
import { useBusiness } from '../business/useBusiness'
import { businessKey } from '../business/queryKeys'
import { useSettings } from '../settings/useSettings'
import { JournalEntryForm } from './JournalEntryForm'

export function NewJournalEntryPage() {
  const business = useBusiness()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const accounts = useQuery({
    queryKey: businessKey(business.id, 'accounts', 'active'),
    queryFn: () => accountsApi.listAll(business.id, { active: true }),
  })
  // The lock date (R11) and the latest date (R12) only improve the form's feedback; the server enforces them either way.
  const settings = useSettings(business.id)
  const post = useMutation({
    mutationFn: (request: JournalEntryRequest) => journalApi.post(business.id, request),
    onSuccess: async (entry) => {
      // Balances, reports and lists all change with a posting.
      await queryClient.invalidateQueries({ queryKey: businessKey(business.id) })
      navigate(`/b/${business.id}/journal/${entry.id}`, { state: { posted: true } })
    },
  })

  return (
    <div>
      <PageHeader
        title="New journal entry"
        subtitle="Posted entries can't be edited; mistakes are corrected with a reversing entry."
      />
      {accounts.isPending ? (
        <Loading />
      ) : accounts.isError ? (
        <ErrorNotice error={accounts.error} />
      ) : accounts.data.length < 2 ? (
        <div className="space-y-3 text-sm text-slate-600">
          <p>You need at least two active accounts before you can post an entry.</p>
          <ButtonLink to={`/b/${business.id}/accounts`}>Go to accounts</ButtonLink>
        </div>
      ) : (
        <JournalEntryForm
          accounts={accounts.data}
          defaultDate={today()}
          lockedThrough={settings.data?.lockedThrough}
          fiscalYearEndMonth={settings.data?.fiscalYearEndMonth}
          onSubmit={(request) => post.mutate(request)}
          submitting={post.isPending}
          error={post.error}
          onCancel={() => navigate(`/b/${business.id}/journal`)}
        />
      )}
    </div>
  )
}
