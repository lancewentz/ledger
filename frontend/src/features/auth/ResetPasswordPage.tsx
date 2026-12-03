import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Button, Notice, TextField } from '../../components/ui'
import { useAuth } from './AuthContext'
import { AuthCard } from './AuthCard'
import { newPasswordFields, PASSWORD_HINT, passwordsMatch } from './passwords'

const schema = z.object(newPasswordFields).refine(passwordsMatch, { path: ['confirm'], message: "The passwords don't match." })
type Values = z.infer<typeof schema>

export function ResetPasswordPage() {
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const navigate = useNavigate()
  const { signOut } = useAuth()
  const { register, handleSubmit, formState } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { password: '', confirm: '' },
  })
  const reset = useMutation({
    mutationFn: (v: Values) => authApi.resetPassword(token, v.password),
    onSuccess: () => {
      // The reset invalidated every earlier login, including one in this tab.
      signOut('logout')
      navigate('/login', { replace: true, state: { message: 'Your password was changed. Sign in with the new one.' } })
    },
  })

  if (!token) return <InvalidLink />
  if (isApiError(reset.error, 'invalid-token')) return <InvalidLink />

  return (
    <AuthCard title="Choose a new password">
      <form onSubmit={handleSubmit((v) => reset.mutate(v))} className="space-y-4" noValidate>
        <ErrorNotice error={reset.error} />
        <TextField
          label="New password"
          type="password"
          autoComplete="new-password"
          autoFocus
          hint={PASSWORD_HINT}
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <TextField
          label="Repeat the new password"
          type="password"
          autoComplete="new-password"
          error={formState.errors.confirm?.message}
          {...register('confirm')}
        />
        <Button type="submit" variant="primary" className="w-full" busy={reset.isPending}>
          Change password
        </Button>
      </form>
    </AuthCard>
  )
}

function InvalidLink() {
  return (
    <AuthCard title="This link doesn't work">
      <Notice tone="error">The link is invalid, has expired, or has already been used.</Notice>
      <p className="mt-4 text-sm">
        <Link to="/forgot-password" className="text-teal-700 hover:underline">
          Send a new link
        </Link>
      </p>
    </AuthCard>
  )
}
