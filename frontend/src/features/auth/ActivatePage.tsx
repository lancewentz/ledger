import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'

import { isApiError } from '../../api/client'
import { authApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Button, Notice, TextField } from '../../components/ui'
import { useAuth } from './AuthContext'
import { AuthCard } from './AuthCard'
import { newPasswordFields, PASSWORD_HINT, passwordsMatch } from './passwords'

const schema = z
  .object({
    displayName: z.string().trim().min(1, 'Enter your name.').max(100, 'At most 100 characters.'),
    ...newPasswordFields,
  })
  .refine(passwordsMatch, { path: ['confirm'], message: "The passwords don't match." })
type Values = z.infer<typeof schema>

/** `/activate?token=`: an invited user sets a name and password, and is signed in. */
export function ActivatePage() {
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const navigate = useNavigate()
  const { signIn } = useAuth()
  const { register, handleSubmit, formState } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { displayName: '', password: '', confirm: '' },
  })
  const activate = useMutation({
    mutationFn: (v: Values) => authApi.activate(token, v.displayName, v.password),
    onSuccess: (session) => {
      signIn(session)
      navigate('/', { replace: true })
    },
  })

  if (!token || isApiError(activate.error, 'invalid-token')) {
    return (
      <AuthCard title="This invitation doesn't work">
        <Notice tone="error">
          The link is invalid, has expired, or has already been used. Ask the person who invited you to send a new one.
        </Notice>
      </AuthCard>
    )
  }

  return (
    <AuthCard title="Welcome to Ledger">
      <form onSubmit={handleSubmit((v) => activate.mutate(v))} className="space-y-4" noValidate>
        <p className="text-sm text-slate-600">Set your name and a password to activate your account.</p>
        <ErrorNotice error={activate.error} />
        <TextField
          label="Your name"
          autoComplete="name"
          autoFocus
          error={formState.errors.displayName?.message}
          {...register('displayName')}
        />
        <TextField
          label="Password"
          type="password"
          autoComplete="new-password"
          hint={PASSWORD_HINT}
          error={formState.errors.password?.message}
          {...register('password')}
        />
        <TextField
          label="Repeat the password"
          type="password"
          autoComplete="new-password"
          error={formState.errors.confirm?.message}
          {...register('confirm')}
        />
        <Button type="submit" variant="primary" className="w-full" busy={activate.isPending}>
          Activate account
        </Button>
      </form>
    </AuthCard>
  )
}
