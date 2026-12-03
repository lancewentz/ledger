// Types matching the back-end DTOs (DESIGN.md §7). Money is always a string ("1500.00"); dates are ISO "YYYY-MM-DD";
// instants are ISO timestamps.

export type Money = string
export type IsoDate = string
export type Instant = string

export type AccountType = 'ASSET' | 'LIABILITY' | 'EQUITY' | 'REVENUE' | 'EXPENSE'
export const ACCOUNT_TYPES: readonly AccountType[] = ['ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE']

export type BusinessStatus = 'ACTIVE' | 'SUSPENDED'
export type MembershipRole = 'BUSINESS_ADMIN' | 'USER'
export type UserStatus = 'INVITED' | 'ACTIVE' | 'DEACTIVATED'

export interface PageResponse<T> {
  content: T[]
  page: number
  size: number
  totalElements: number
  totalPages: number
}

// ---- Auth (§7.1)

export interface User {
  id: number
  email: string
  displayName: string
  systemAdmin: boolean
}

export interface MyBusiness {
  id: number
  name: string
  status: BusinessStatus
  role: MembershipRole
}

export interface MeResponse {
  user: User
  businesses: MyBusiness[]
}

export interface LoginResponse extends MeResponse {
  token: string
  expiresAt: Instant
}

export interface TokenResponse {
  token: string
  expiresAt: Instant
}

// ---- Accounts (§7.2)

export interface AccountSummary {
  id: number
  code: string
  name: string
  type: AccountType
  parentId: number | null
  description: string | null
  active: boolean
}

export interface Account extends AccountSummary {
  hasPostings: boolean
  balance: Money
  createdAt: Instant
  updatedAt: Instant
}

export interface AccountRequest {
  code: string
  name: string
  type: AccountType
  description: string | null
  parentId: number | null
}

// ---- Journal (§7.3)

export interface JournalEntrySummary {
  id: number
  entryNumber: number
  entryDate: IsoDate
  description: string
  reference: string | null
  reversesEntryId: number | null
  total: Money
}

export interface JournalLine {
  lineNumber: number
  accountId: number
  accountCode: string
  accountName: string
  debit: Money
  credit: Money
  memo: string | null
}

export interface JournalEntry extends JournalEntrySummary {
  reversedByEntryId: number | null
  createdBy: number
  createdAt: Instant
  lines: JournalLine[]
}

export interface JournalLineRequest {
  accountId: number
  debit: Money
  credit: Money
  memo: string | null
}

export interface JournalEntryRequest {
  entryDate: IsoDate
  description: string
  reference: string | null
  lines: JournalLineRequest[]
}

export interface ReverseRequest {
  entryDate?: IsoDate
  description?: string
}

// ---- Reports (§7.4)

export interface LedgerLine {
  entryId: number
  entryNumber: number
  entryDate: IsoDate
  description: string
  reference: string | null
  lineNumber: number
  debit: Money
  credit: Money
  memo: string | null
  balance: Money
}

export interface AccountLedger {
  accountId: number
  code: string
  name: string
  type: AccountType
  from: IsoDate | null
  to: IsoDate
  generatedAt: Instant
  openingBalance: Money
  lines: LedgerLine[]
  totalDebits: Money
  totalCredits: Money
  closingBalance: Money
}

export interface TrialBalanceRow {
  accountId: number
  code: string
  name: string
  type: AccountType
  debit: Money
  credit: Money
}

export interface TrialBalance {
  asOf: IsoDate
  generatedAt: Instant
  accounts: TrialBalanceRow[]
  totalDebits: Money
  totalCredits: Money
  balanced: boolean
}

/** A report line; the balance sheet's computed "current net income" line has no account. */
export interface ReportLine {
  accountId: number | null
  code: string | null
  name: string
  type: AccountType | null
  amount: Money
}

export interface ReportSection {
  lines: ReportLine[]
  total: Money
}

export interface BalanceSheet {
  asOf: IsoDate
  generatedAt: Instant
  assets: ReportSection
  liabilities: ReportSection
  equity: ReportSection
  currentNetIncome: Money
  totalLiabilitiesAndEquity: Money
  balanced: boolean
}

export interface IncomeStatement {
  from: IsoDate | null
  to: IsoDate
  generatedAt: Instant
  revenue: ReportSection
  expenses: ReportSection
  netIncome: Money
}

// ---- Members and administration (§7.5, §7.6)

export interface Member {
  userId: number
  email: string
  displayName: string
  role: MembershipRole
  active: boolean
  userStatus: UserStatus
}

export interface InviteRequest {
  email: string
  displayName: string
  role: MembershipRole
}

export interface AdminInviteRequest {
  email: string
  displayName: string
}

export interface Business {
  id: number
  name: string
  status: BusinessStatus
  memberCount: number
  createdAt: Instant
  updatedAt: Instant
}

export interface BusinessCreateRequest {
  name: string
  admin: AdminInviteRequest
}

export interface UserSummary {
  id: number
  email: string
  displayName: string
  status: UserStatus
  systemAdmin: boolean
  businessCount: number
}
