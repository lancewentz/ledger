import type { AccountType, BusinessStatus, MembershipRole, UserStatus } from '../api/types'

export const accountTypeLabel: Record<AccountType, string> = {
  ASSET: 'Assets',
  LIABILITY: 'Liabilities',
  EQUITY: 'Equity',
  REVENUE: 'Revenue',
  EXPENSE: 'Expenses',
}

export const accountTypeSingular: Record<AccountType, string> = {
  ASSET: 'Asset',
  LIABILITY: 'Liability',
  EQUITY: 'Equity',
  REVENUE: 'Revenue',
  EXPENSE: 'Expense',
}

export const roleLabel: Record<MembershipRole, string> = {
  BUSINESS_ADMIN: 'Business admin',
  USER: 'User',
}

export const userStatusLabel: Record<UserStatus, string> = {
  INVITED: 'Invited',
  ACTIVE: 'Active',
  DEACTIVATED: 'Deactivated',
}

export const businessStatusLabel: Record<BusinessStatus, string> = {
  ACTIVE: 'Active',
  SUSPENDED: 'Suspended',
}
