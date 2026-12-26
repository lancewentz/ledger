// Types matching the back-end DTOs (DESIGN.md §7). Money is always a string ("1500.00"); dates are ISO "YYYY-MM-DD";
// instants are ISO timestamps.

export type Money = string
export type IsoDate = string
export type Instant = string

export type AccountType = 'ASSET' | 'LIABILITY' | 'EQUITY' | 'REVENUE' | 'EXPENSE'
export const ACCOUNT_TYPES: readonly AccountType[] = ['ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE']
/** An optional marker the reports rely on: CASH only on assets, DRAWS only on equity (§5.1). */
export type AccountSubtype = 'CASH' | 'DRAWS'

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
  /** Sign-in methods (v1.3); every active user has at least one. */
  hasPassword: boolean
  googleConnected: boolean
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

/** What a still-usable email link belongs to (POST /auth/activate/check, /auth/reset-password/check). */
export interface LinkCheckResponse {
  email: string
  displayName: string
}

export interface TokenResponse {
  token: string
  expiresAt: Instant
}

/** `GET /auth/providers` (v1.3): `google` is null when Google sign-in is not configured. */
export interface ProvidersResponse {
  google: GoogleProvider | null
}

export interface GoogleProvider {
  clientId: string
  authorizationUri: string
  /** Must be sent to Google exactly as given: the back end uses the same one for the code exchange. */
  redirectUri: string
}

/** What the Google callback page posts: the code from Google, plus the PKCE verifier and nonce it created. */
export interface GoogleCode {
  code: string
  codeVerifier: string
  nonce: string
}

// ---- Accounts (§7.2)

export interface AccountSummary {
  id: number
  code: string
  name: string
  type: AccountType
  subtype: AccountSubtype | null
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
  subtype: AccountSubtype | null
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
  /** The poster's display name (null only if the user record is missing). */
  createdByName: string | null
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

/** A trial balance row; the computed "Retained earnings" row (no Retained Earnings account set) has no account. */
export interface TrialBalanceRow {
  accountId: number | null
  code: string | null
  name: string
  type: AccountType
  subtype: AccountSubtype | null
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

/** A report line; the balance sheet's computed "Current year net income" and "Retained earnings" lines have no account. */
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
  /** The Retained Earnings line: earlier fiscal years' income, plus the account's own postings if one is set. */
  retainedEarnings: Money
  /** Net income of the fiscal year containing asOf, up to asOf. */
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

// ---- Year-end settings (§5.5, §7.5)

export interface FiscalYear {
  start: IsoDate
  end: IsoDate
}

export interface BusinessSettings {
  /** 1–12: the fiscal year ends on the last day of this month. */
  fiscalYearEndMonth: number
  retainedEarningsAccount: { id: number; code: string; name: string } | null
  /** Entries dated on or before this are rejected (R11); null when nothing is locked. */
  lockedThrough: IsoDate | null
  lockedThroughChangedAt: Instant | null
  lockedThroughChangedBy: { id: number; displayName: string } | null
  /** The fiscal year containing today. */
  currentFiscalYear: FiscalYear
}

export interface SettingsRequest {
  fiscalYearEndMonth: number
  retainedEarningsAccountId: number | null
  lockedThrough: IsoDate | null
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
  /** Also add the starter chart of accounts (DESIGN.md §5.6). Missing means false. */
  starterChart?: boolean
}

export interface UserSummary {
  id: number
  email: string
  displayName: string
  status: UserStatus
  systemAdmin: boolean
  businessCount: number
  googleConnected: boolean
  /** Null if the user has never logged in (v1.4). */
  lastLoginAt: Instant | null
}

// ---- Usage (§7.6, v1.4). User counts leave out system admins.

export interface UsageSummary {
  activeUsers: number
  usersLoggedInLast7Days: number
  usersLoggedInLast30Days: number
  invitedUsers: number
  activeBusinesses: number
  businessesPostedLast30Days: number
  entriesPostedLast30Days: number
}

/** Counts and a timestamp only, never accounting data. Entries count by when they were posted. */
export interface BusinessActivity {
  id: number
  name: string
  status: BusinessStatus
  memberCount: number
  entriesLast30Days: number
  totalEntries: number
  /** Null if the business never posted. */
  lastPostedAt: Instant | null
}
