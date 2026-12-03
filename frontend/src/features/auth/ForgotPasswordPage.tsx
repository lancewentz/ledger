import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { Link } from 'react-router'
import { z } from 'zod'

import { authApi } from '../../api/endpoints'
import { ErrorNotice } from '../../components/errors'
import { Button, Notice, TextField } from '../../components/ui'
import { AuthCard } from './AuthCard'

const schema = z.object({ email: z.email('Enter a valid email address.') })
type Values = z.infer<typeof schema>

export function ForgotPasswordPage() {
  const { register, handleSubmit, formState } = useForm<Values>({
    resolver: zodResolver(schema),
    defaultValues: { email: '' },
  })
  const send = useMutation({ mutationFn: (v: Values) => authApi.forgotPassword(v.email.trim()) })

  return (
    <AuthCard
      title="Reset your password"
      footer={
        <Link to="/login" className="text-teal-700 hover:underline">
          Back to sign in
        </Link>
      }
    >
      {send.isSuccess ? (
        // Same message whether or not the email has an account (DESIGN.md §8.1).
        <Notice tone="success">
          If an account exists for that email, we sent a link to reset the password. The link works for one hour.
        </Notice>
      ) : (
        <form onSubmit={handleSubmit((v) => send.mutate(v))} className="space-y-4" noValidate>
          <p className="text-sm text-slate-600">Enter your email and we'll send you a link to choose a new password.</p>
          <ErrorNotice error={send.error} />
          <TextField
            label="Email"
            type="email"
            autoComplete="username"
            autoFocus
            error={formState.errors.email?.message}
            {...register('email')}
          />
          <Button type="submit" variant="primary" className="w-full" busy={send.isPending}>
            Send link
          </Button>
        </form>
      )}
    </AuthCard>
  )
}
