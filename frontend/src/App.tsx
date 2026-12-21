// Routes (DESIGN.md §8.1).

import { createBrowserRouter, Navigate, type RouteObject } from 'react-router'

import { AppShell } from './components/AppShell'
import { NotFoundPage, RouteError } from './components/NotFound'
import { AccountLedgerPage } from './features/accounts/AccountLedgerPage'
import { AccountsPage } from './features/accounts/AccountsPage'
import { AdminBusinessPage } from './features/admin/AdminBusinessPage'
import { AdminBusinessesPage } from './features/admin/AdminBusinessesPage'
import { AdminLayout } from './features/admin/AdminLayout'
import { AdminUsagePage } from './features/admin/AdminUsagePage'
import { AdminUsersPage } from './features/admin/AdminUsersPage'
import { ActivatePage } from './features/auth/ActivatePage'
import { ForgotPasswordPage } from './features/auth/ForgotPasswordPage'
import { GoogleCallbackPage } from './features/auth/GoogleCallbackPage'
import { HomePage } from './features/auth/HomePage'
import { LoginPage } from './features/auth/LoginPage'
import { MyAccountPage } from './features/auth/MyAccountPage'
import { RequireAuth, RequireSystemAdmin } from './features/auth/RequireAuth'
import { ResetPasswordPage } from './features/auth/ResetPasswordPage'
import { BusinessLayout } from './features/business/BusinessLayout'
import { DashboardPage } from './features/dashboard/DashboardPage'
import { JournalEntryPage } from './features/journal/JournalEntryPage'
import { JournalListPage } from './features/journal/JournalListPage'
import { NewJournalEntryPage } from './features/journal/NewJournalEntryPage'
import { MembersPage } from './features/members/MembersPage'
import { BalanceSheetPage } from './features/reports/BalanceSheetPage'
import { IncomeStatementPage } from './features/reports/IncomeStatementPage'
import { TrialBalancePage } from './features/reports/TrialBalancePage'
import { SettingsPage } from './features/settings/SettingsPage'

export const routes: RouteObject[] = [
  {
    errorElement: <RouteError />,
    children: [
      { path: '/login', element: <LoginPage /> },
      { path: '/forgot-password', element: <ForgotPasswordPage /> },
      { path: '/reset-password', element: <ResetPasswordPage /> },
      { path: '/activate', element: <ActivatePage /> },
      { path: '/auth/google/callback', element: <GoogleCallbackPage /> },
      {
        element: <RequireAuth />,
        children: [
          {
            element: <AppShell />,
            children: [
              { path: '/', element: <HomePage /> },
              { path: '/account', element: <MyAccountPage /> },
              {
                path: '/b/:businessId',
                element: <BusinessLayout />,
                children: [
                  { index: true, element: <DashboardPage /> },
                  { path: 'accounts', element: <AccountsPage /> },
                  { path: 'accounts/:accountId', element: <AccountLedgerPage /> },
                  { path: 'journal', element: <JournalListPage /> },
                  { path: 'journal/new', element: <NewJournalEntryPage /> },
                  { path: 'journal/:entryId', element: <JournalEntryPage /> },
                  { path: 'reports/trial-balance', element: <TrialBalancePage /> },
                  { path: 'reports/balance-sheet', element: <BalanceSheetPage /> },
                  { path: 'reports/income-statement', element: <IncomeStatementPage /> },
                  { path: 'members', element: <MembersPage /> },
                  { path: 'settings', element: <SettingsPage /> },
                  { path: '*', element: <NotFoundPage /> },
                ],
              },
              {
                path: '/admin',
                element: <RequireSystemAdmin />,
                children: [
                  {
                    element: <AdminLayout />,
                    children: [
                      // The Businesses tab is highlighted only under /admin/businesses.
                      { index: true, element: <Navigate to="businesses" replace /> },
                      { path: 'businesses', element: <AdminBusinessesPage /> },
                      { path: 'businesses/:id', element: <AdminBusinessPage /> },
                      { path: 'users', element: <AdminUsersPage /> },
                      { path: 'usage', element: <AdminUsagePage /> },
                    ],
                  },
                ],
              },
              { path: '*', element: <NotFoundPage /> },
            ],
          },
        ],
      },
    ],
  },
]

export const router = createBrowserRouter(routes)
