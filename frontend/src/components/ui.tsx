// Small shared UI pieces styled with Tailwind.

import {
  useEffect,
  useId,
  useRef,
  useState,
  type ButtonHTMLAttributes,
  type InputHTMLAttributes,
  type ReactNode,
  type Ref,
  type SelectHTMLAttributes,
  type TextareaHTMLAttributes,
} from 'react'
import { Link, type LinkProps } from 'react-router'

import { isNegative, formatMoney } from '../lib/money'

const cx = (...classes: (string | false | null | undefined)[]) => classes.filter(Boolean).join(' ')
export { cx }

// ---- Buttons

type Variant = 'primary' | 'secondary' | 'danger' | 'ghost'

// Every action button looks the same site wide (filled teal); only risky actions (danger) stand out in red, and ghost
// is for text-like actions such as "+ Add line". `secondary` is kept as a name for the default but no longer differs.
const filled = 'bg-teal-700 text-white hover:bg-teal-800 disabled:bg-teal-700/50'

const variants: Record<Variant, string> = {
  primary: filled,
  secondary: filled,
  danger: 'bg-white text-red-700 ring-1 ring-red-300 hover:bg-red-50 disabled:text-red-300',
  ghost: 'text-teal-800 hover:bg-teal-50 disabled:text-slate-400',
}

const buttonBase =
  'inline-flex items-center justify-center gap-1.5 rounded-md text-sm font-medium whitespace-nowrap ' +
  'focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal-600 disabled:cursor-not-allowed'

export function Button({
  variant = 'secondary',
  busy,
  small,
  className,
  children,
  disabled,
  type = 'button',
  ...props
}: ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: Variant
  busy?: boolean
  /** Less padding, for actions inside a table row so they don't make the row taller. */
  small?: boolean
}) {
  return (
    <button
      type={type}
      className={cx(buttonBase, small ? 'px-2 py-0.5' : 'px-3 py-1.5', variants[variant], className)}
      disabled={disabled || busy}
      {...props}
    >
      {busy && <Spinner small />}
      {children}
    </button>
  )
}

export function ButtonLink({ variant = 'secondary', className, ...props }: LinkProps & { variant?: Variant }) {
  return <Link className={cx(buttonBase, 'px-3 py-1.5', variants[variant], className)} {...props} />
}

// ---- Form fields

const inputBase =
  'block w-full rounded-md border-0 px-2.5 py-1.5 text-sm text-slate-900 ring-1 ring-slate-300 ring-inset ' +
  'placeholder:text-slate-400 focus:ring-2 focus:ring-teal-600 disabled:bg-slate-100 disabled:text-slate-500'

export function Field({
  label,
  error,
  hint,
  children,
  htmlFor,
}: {
  label: string
  error?: string
  hint?: string
  children: ReactNode
  htmlFor: string
}) {
  return (
    <div className="space-y-1">
      <label htmlFor={htmlFor} className="block text-sm font-medium text-slate-700">
        {label}
      </label>
      {children}
      {hint && !error && <p className="text-xs text-slate-500">{hint}</p>}
      {error && (
        <p className="text-xs text-red-700" role="alert">
          {error}
        </p>
      )}
    </div>
  )
}

type InputProps = InputHTMLAttributes<HTMLInputElement> & { ref?: Ref<HTMLInputElement>; invalid?: boolean }

export function Input({ className, invalid, ...props }: InputProps) {
  return (
    <input
      className={cx(inputBase, invalid && 'ring-red-400', className)}
      aria-invalid={invalid || undefined}
      {...props}
    />
  )
}

export function TextField({
  label,
  error,
  hint,
  id,
  ...props
}: InputProps & { label: string; error?: string; hint?: string }) {
  const generated = useId()
  const inputId = id ?? generated
  return (
    <Field label={label} error={error} hint={hint} htmlFor={inputId}>
      <Input id={inputId} invalid={!!error} {...props} />
    </Field>
  )
}

/** A password input with an eye button that shows or hides what was typed. */
export function PasswordField({
  label,
  error,
  hint,
  id,
  className,
  ...props
}: Omit<InputProps, 'type'> & { label: string; error?: string; hint?: string }) {
  const generated = useId()
  const inputId = id ?? generated
  const [visible, setVisible] = useState(false)
  return (
    <Field label={label} error={error} hint={hint} htmlFor={inputId}>
      <div className="relative">
        <Input
          id={inputId}
          type={visible ? 'text' : 'password'}
          invalid={!!error}
          className={cx('pr-9', className)}
          {...props}
        />
        <button
          type="button"
          aria-label="Show password"
          aria-pressed={visible}
          title={visible ? 'Hide password' : 'Show password'}
          aria-controls={inputId}
          onClick={() => setVisible((v) => !v)}
          className="absolute inset-y-0 right-0 flex items-center rounded-r-md px-2.5 text-slate-500 hover:text-slate-800 focus-visible:outline-2 focus-visible:outline-offset-[-2px] focus-visible:outline-teal-600"
        >
          <svg viewBox="0 0 24 24" className="size-4" fill="none" stroke="currentColor" strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
            <path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z" />
            <circle cx="12" cy="12" r="3" />
            {visible && <path d="M3 3l18 18" />}
          </svg>
        </button>
      </div>
    </Field>
  )
}

type SelectProps = SelectHTMLAttributes<HTMLSelectElement> & { ref?: Ref<HTMLSelectElement>; invalid?: boolean }

export function Select({ className, invalid, ...props }: SelectProps) {
  return (
    <select
      className={cx(inputBase, 'pr-8', invalid && 'ring-red-400', className)}
      aria-invalid={invalid || undefined}
      {...props}
    />
  )
}

export function SelectField({
  label,
  error,
  hint,
  id,
  ...props
}: SelectProps & { label: string; error?: string; hint?: string }) {
  const generated = useId()
  const selectId = id ?? generated
  return (
    <Field label={label} error={error} hint={hint} htmlFor={selectId}>
      <Select id={selectId} invalid={!!error} {...props} />
    </Field>
  )
}

export function TextAreaField({
  label,
  error,
  id,
  className,
  ...props
}: TextareaHTMLAttributes<HTMLTextAreaElement> & { ref?: Ref<HTMLTextAreaElement>; label: string; error?: string }) {
  const generated = useId()
  const areaId = id ?? generated
  return (
    <Field label={label} error={error} htmlFor={areaId}>
      <textarea id={areaId} className={cx(inputBase, className)} aria-invalid={!!error || undefined} {...props} />
    </Field>
  )
}

// ---- Layout pieces

export function PageHeader({ title, subtitle, actions }: { title: ReactNode; subtitle?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-5 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h1 className="text-xl font-semibold text-slate-900">{title}</h1>
        {subtitle && <p className="mt-0.5 text-sm text-slate-500">{subtitle}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}

export function Card({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cx('rounded-lg bg-white shadow-sm ring-1 ring-slate-200', className)}>{children}</div>
}

export function Badge({ tone = 'slate', children }: { tone?: 'slate' | 'green' | 'amber' | 'red' | 'teal'; children: ReactNode }) {
  const tones = {
    slate: 'bg-slate-100 text-slate-700',
    green: 'bg-green-50 text-green-800 ring-green-600/20',
    amber: 'bg-amber-50 text-amber-800 ring-amber-600/20',
    red: 'bg-red-50 text-red-700 ring-red-600/20',
    teal: 'bg-teal-50 text-teal-800 ring-teal-600/20',
  }
  return (
    <span className={cx('inline-flex items-center rounded px-1.5 py-0.5 text-xs font-medium ring-1 ring-inset ring-transparent', tones[tone])}>
      {children}
    </span>
  )
}

export function Spinner({ small }: { small?: boolean }) {
  return (
    <span
      aria-hidden
      className={cx(
        'inline-block animate-spin rounded-full border-2 border-current border-r-transparent',
        small ? 'h-3.5 w-3.5' : 'h-5 w-5',
      )}
    />
  )
}

export function Loading({ label = 'Loading…' }: { label?: string }) {
  return (
    <div className="flex items-center gap-2 py-8 text-sm text-slate-500" role="status">
      <Spinner /> {label}
    </div>
  )
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="py-6 text-center text-sm text-slate-500">{children}</p>
}

export function Notice({ tone = 'info', children }: { tone?: 'info' | 'success' | 'error'; children: ReactNode }) {
  const tones = {
    info: 'bg-sky-50 text-sky-900 ring-sky-200',
    success: 'bg-green-50 text-green-900 ring-green-200',
    error: 'bg-red-50 text-red-900 ring-red-200',
  }
  return (
    <div className={cx('rounded-md px-3 py-2 text-sm ring-1', tones[tone])} role={tone === 'error' ? 'alert' : 'status'}>
      {children}
    </div>
  )
}

// ---- Amounts

/** A right-aligned amount with two decimals and thousands separators; reports show negatives in parentheses. */
export function Amount({ value, parens, blankZero }: { value: string | null | undefined; parens?: boolean; blankZero?: boolean }) {
  if (blankZero && (!value || /^-?0+(\.0+)?$/.test(value))) return null
  return (
    <span className={cx('tabular-nums', isNegative(value) && 'text-red-700')}>{formatMoney(value, { parens })}</span>
  )
}

// ---- Tables

/**
 * Header cells stick to the top of the window while a long table scrolls. That only works when no ancestor scrolls,
 * so the wrapper scrolls sideways only on small screens (where wide tables need it and the header doesn't stick).
 */
export const tableScroll = 'overflow-x-auto md:overflow-x-visible'

export function Table({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <div className={tableScroll}>
      <table className={cx('min-w-full text-sm', className)}>{children}</table>
    </div>
  )
}

/**
 * Sticky header cell: white background so rows scroll under it, and an inset shadow as its bottom line (a thead
 * border would stay behind). Rounded top corners match a Card the table sits at the top of.
 */
export const stickyTh =
  'sticky top-0 z-10 bg-white shadow-[inset_0_-1px_0_var(--color-slate-200)] first:rounded-tl-lg last:rounded-tr-lg'

export const th = cx('px-3 py-1.5 text-left text-xs font-semibold tracking-wide text-slate-500 uppercase', stickyTh)
export const thRight = cx(th, 'text-right')
export const td = 'px-3 py-1.5 text-slate-800'
export const tdRight = cx(td, 'text-right tabular-nums')

// ---- Dialog

/** A modal built on the native <dialog> element (focus trap and Escape for free). */
export function Dialog({
  open,
  onClose,
  title,
  children,
  wide,
}: {
  open: boolean
  onClose: () => void
  title: string
  children: ReactNode
  wide?: boolean
}) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const dialog = ref.current
    if (!dialog) return
    if (open && !dialog.open) {
      if (typeof dialog.showModal === 'function') dialog.showModal()
      else dialog.setAttribute('open', '')
    } else if (!open && dialog.open) {
      if (typeof dialog.close === 'function') dialog.close()
      else dialog.removeAttribute('open')
    }
  }, [open])
  const titleId = useId()
  return (
    <dialog
      ref={ref}
      aria-labelledby={titleId}
      onCancel={(e) => {
        e.preventDefault()
        onClose()
      }}
      className={cx(
        'm-auto w-full rounded-lg p-0 shadow-xl backdrop:bg-slate-900/40',
        wide ? 'max-w-2xl' : 'max-w-md',
      )}
    >
      {open && (
        <div className="p-5">
          <div className="mb-4 flex items-start justify-between gap-4">
            <h2 id={titleId} className="text-lg font-semibold text-slate-900">
              {title}
            </h2>
            <button type="button" onClick={onClose} className="text-slate-400 hover:text-slate-600" aria-label="Close">
              ✕
            </button>
          </div>
          {children}
        </div>
      )}
    </dialog>
  )
}

// ---- Pagination

export function Pagination({
  page,
  totalPages,
  totalElements,
  onPage,
}: {
  page: number
  totalPages: number
  totalElements: number
  onPage: (page: number) => void
}) {
  if (totalPages <= 1) return null
  return (
    <div className="flex items-center justify-between border-t border-slate-200 px-3 py-2 text-sm text-slate-600">
      <span>
        Page {page + 1} of {totalPages} · {totalElements} total
      </span>
      <div className="flex gap-2">
        <Button onClick={() => onPage(page - 1)} disabled={page <= 0}>
          Previous
        </Button>
        <Button onClick={() => onPage(page + 1)} disabled={page + 1 >= totalPages}>
          Next
        </Button>
      </div>
    </div>
  )
}
