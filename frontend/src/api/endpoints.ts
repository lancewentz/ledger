// Endpoint functions, one per API operation (DESIGN.md §7). Business-scoped calls take the business id from the URL
// the user is on, never from a form.

import { request, type Query } from './client'
import type {
  Account,
  AccountLedger,
  AccountRequest,
  AccountSummary,
  AdminInviteRequest,
  BalanceSheet,
  Business,
  BusinessActivity,
  BusinessSettings,
  BusinessCreateRequest,
  GoogleCode,
  IncomeStatement,
  InviteRequest,
  IsoDate,
  JournalEntry,
  JournalEntryRequest,
  JournalEntrySummary,
  LinkCheckResponse,
  LoginResponse,
  MeResponse,
  Member,
  MembershipRole,
  PageResponse,
  ProvidersResponse,
  ReverseRequest,
  SettingsRequest,
  TokenResponse,
  TrialBalance,
  UsageSummary,
  UserSummary,
} from './types'

const b = (businessId: number) => `/businesses/${businessId}`

export const authApi = {
  login: (email: string, password: string) =>
    request<LoginResponse>('/auth/login', { method: 'POST', body: { email, password } }),
  me: () => request<MeResponse>('/auth/me'),
  updateMe: (displayName: string) => request<MeResponse>('/auth/me', { method: 'PUT', body: { displayName } }),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<TokenResponse>('/auth/change-password', { method: 'POST', body: { currentPassword, newPassword } }),
  activate: (token: string, displayName: string, password: string) =>
    request<LoginResponse>('/auth/activate', { method: 'POST', body: { token, displayName, password } }),
  checkInvitation: (token: string) =>
    request<LinkCheckResponse>('/auth/activate/check', { method: 'POST', body: { token } }),
  checkResetLink: (token: string) =>
    request<LinkCheckResponse>('/auth/reset-password/check', { method: 'POST', body: { token } }),
  forgotPassword: (email: string) => request<void>('/auth/forgot-password', { method: 'POST', body: { email } }),
  resetPassword: (token: string, password: string) =>
    request<void>('/auth/reset-password', { method: 'POST', body: { token, password } }),
  // Sign in with Google (v1.3, DESIGN.md §5.4)
  providers: () => request<ProvidersResponse>('/auth/providers'),
  googleLogin: (google: GoogleCode) => request<LoginResponse>('/auth/google/login', { method: 'POST', body: google }),
  activateWithGoogle: (token: string, displayName: string, google: GoogleCode) =>
    request<LoginResponse>('/auth/activate/google', { method: 'POST', body: { token, displayName, ...google } }),
  connectGoogle: (google: GoogleCode, currentPassword: string) =>
    request<MeResponse>('/auth/google/connect', { method: 'POST', body: { ...google, currentPassword } }),
  disconnectGoogle: (currentPassword: string) =>
    request<TokenResponse>('/auth/google/disconnect', { method: 'POST', body: { currentPassword } }),
}

export interface AccountFilter extends Query {
  type?: string
  active?: boolean
  q?: string
  page?: number
  size?: number
  sort?: string
}

export const accountsApi = {
  list: (businessId: number, filter: AccountFilter = {}) =>
    request<PageResponse<AccountSummary>>(`${b(businessId)}/accounts`, { query: filter }),
  /** Every account matching the filter, across pages (a chart of accounts is small but may pass one page). */
  listAll: async (businessId: number, filter: AccountFilter = {}): Promise<AccountSummary[]> => {
    const all: AccountSummary[] = []
    for (let page = 0; ; page++) {
      const result = await accountsApi.list(businessId, { ...filter, page, size: 100, sort: 'code,asc' })
      all.push(...result.content)
      if (page + 1 >= result.totalPages) return all
    }
  },
  get: (businessId: number, id: number) => request<Account>(`${b(businessId)}/accounts/${id}`),
  create: (businessId: number, body: AccountRequest) =>
    request<Account>(`${b(businessId)}/accounts`, { method: 'POST', body }),
  update: (businessId: number, id: number, body: AccountRequest) =>
    request<Account>(`${b(businessId)}/accounts/${id}`, { method: 'PUT', body }),
  deactivate: (businessId: number, id: number) =>
    request<Account>(`${b(businessId)}/accounts/${id}/deactivate`, { method: 'POST' }),
  activate: (businessId: number, id: number) =>
    request<Account>(`${b(businessId)}/accounts/${id}/activate`, { method: 'POST' }),
  /** Business admins, only while the business has no accounts (409 `accounts-exist` otherwise). */
  addStarterChart: (businessId: number) =>
    request<AccountSummary[]>(`${b(businessId)}/accounts/starter-chart`, { method: 'POST' }),
  ledger: (businessId: number, id: number, from?: IsoDate, to?: IsoDate) =>
    request<AccountLedger>(`${b(businessId)}/accounts/${id}/ledger`, { query: { from, to } }),
}

export interface JournalFilter extends Query {
  from?: IsoDate
  to?: IsoDate
  accountId?: number
  q?: string
  page?: number
  size?: number
}

export const journalApi = {
  list: (businessId: number, filter: JournalFilter = {}) =>
    request<PageResponse<JournalEntrySummary>>(`${b(businessId)}/journal-entries`, { query: filter }),
  get: (businessId: number, id: number) => request<JournalEntry>(`${b(businessId)}/journal-entries/${id}`),
  post: (businessId: number, body: JournalEntryRequest) =>
    request<JournalEntry>(`${b(businessId)}/journal-entries`, { method: 'POST', body }),
  reverse: (businessId: number, id: number, body: ReverseRequest) =>
    request<JournalEntry>(`${b(businessId)}/journal-entries/${id}/reverse`, { method: 'POST', body }),
}

export const reportsApi = {
  trialBalance: (businessId: number, asOf?: IsoDate) =>
    request<TrialBalance>(`${b(businessId)}/reports/trial-balance`, { query: { asOf } }),
  balanceSheet: (businessId: number, asOf?: IsoDate) =>
    request<BalanceSheet>(`${b(businessId)}/reports/balance-sheet`, { query: { asOf } }),
  incomeStatement: (businessId: number, from?: IsoDate, to?: IsoDate) =>
    request<IncomeStatement>(`${b(businessId)}/reports/income-statement`, { query: { from, to } }),
}

export const settingsApi = {
  get: (businessId: number) => request<BusinessSettings>(`${b(businessId)}/settings`),
  update: (businessId: number, body: SettingsRequest) =>
    request<BusinessSettings>(`${b(businessId)}/settings`, { method: 'PUT', body }),
}

export const membersApi = {
  list: (businessId: number, filter: { active?: boolean; q?: string } = {}) =>
    request<Member[]>(`${b(businessId)}/members`, { query: filter }),
  invite: (businessId: number, body: InviteRequest) =>
    request<Member>(`${b(businessId)}/members`, { method: 'POST', body }),
  changeRole: (businessId: number, userId: number, role: MembershipRole) =>
    request<Member>(`${b(businessId)}/members/${userId}`, { method: 'PUT', body: { role } }),
  deactivate: (businessId: number, userId: number) =>
    request<Member>(`${b(businessId)}/members/${userId}/deactivate`, { method: 'POST' }),
  activate: (businessId: number, userId: number) =>
    request<Member>(`${b(businessId)}/members/${userId}/activate`, { method: 'POST' }),
  resendInvitation: (businessId: number, userId: number) =>
    request<Member>(`${b(businessId)}/members/${userId}/resend-invitation`, { method: 'POST' }),
}

export interface BusinessFilter extends Query {
  status?: string
  q?: string
  page?: number
  size?: number
}

export interface UserFilter extends Query {
  status?: string
  systemAdmin?: boolean
  q?: string
  page?: number
  size?: number
  /** e.g. `lastLoginAt,desc`; the server checks the property. */
  sort?: string
}

export interface ActivityFilter extends Query {
  status?: string
  q?: string
  page?: number
  size?: number
  sort?: string
}

export const adminApi = {
  businesses: (filter: BusinessFilter = {}) =>
    request<PageResponse<Business>>('/admin/businesses', { query: filter }),
  business: (id: number) => request<Business>(`/admin/businesses/${id}`),
  onboard: (body: BusinessCreateRequest) => request<Business>('/admin/businesses', { method: 'POST', body }),
  rename: (id: number, name: string) =>
    request<Business>(`/admin/businesses/${id}`, { method: 'PUT', body: { name } }),
  suspend: (id: number) => request<Business>(`/admin/businesses/${id}/suspend`, { method: 'POST' }),
  reactivate: (id: number) => request<Business>(`/admin/businesses/${id}/reactivate`, { method: 'POST' }),
  members: (id: number) => request<Member[]>(`/admin/businesses/${id}/members`),
  addAdmin: (id: number, body: AdminInviteRequest) =>
    request<Member>(`/admin/businesses/${id}/admins`, { method: 'POST', body }),
  resendMemberInvitation: (id: number, userId: number) =>
    request<Member>(`/admin/businesses/${id}/members/${userId}/resend-invitation`, { method: 'POST' }),
  users: (filter: UserFilter = {}) => request<PageResponse<UserSummary>>('/admin/users', { query: filter }),
  deactivateUser: (id: number) => request<UserSummary>(`/admin/users/${id}/deactivate`, { method: 'POST' }),
  activateUser: (id: number) => request<UserSummary>(`/admin/users/${id}/activate`, { method: 'POST' }),
  resendUserInvitation: (id: number) =>
    request<UserSummary>(`/admin/users/${id}/resend-invitation`, { method: 'POST' }),
  inviteSystemAdmin: (body: AdminInviteRequest) =>
    request<UserSummary>('/admin/system-admins', { method: 'POST', body }),
  usage: () => request<UsageSummary>('/admin/usage'),
  usageBusinesses: (filter: ActivityFilter = {}) =>
    request<PageResponse<BusinessActivity>>('/admin/usage/businesses', { query: filter }),
}
