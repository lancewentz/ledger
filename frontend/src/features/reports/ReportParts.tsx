import type { ReactNode } from 'react'
import { Link } from 'react-router'

import type { ReportSection } from '../../api/types'
import { Amount, Badge, cx, td, tdRight } from '../../components/ui'
import { formatInstant } from '../../lib/dates'

/** Rows for one report section: its lines, then a total row. Amounts use parentheses for negatives (§8.3). */
export function SectionRows({
  title,
  section,
  businessId,
  totalLabel,
}: {
  title: string
  section: ReportSection
  businessId: number
  totalLabel: string
}) {
  return (
    <>
      <tr>
        <th colSpan={2} className="px-3 pt-4 pb-1 text-left text-sm font-semibold text-slate-900">
          {title}
        </th>
      </tr>
      {section.lines.length === 0 && (
        <tr>
          <td className={`${td} pl-6 text-slate-400`} colSpan={2}>
            None
          </td>
        </tr>
      )}
      {section.lines.map((line) => (
        <tr key={line.accountId ?? line.name}>
          <td className={`${td} pl-6`}>
            {line.accountId !== null ? (
              <Link to={`/b/${businessId}/accounts/${line.accountId}`} className="hover:underline">
                <span className="font-mono text-xs whitespace-nowrap text-slate-500">{line.code}</span> {line.name}
              </Link>
            ) : (
              <span className="italic">{line.name}</span>
            )}
          </td>
          <td className={tdRight}>
            <Amount value={line.amount} parens />
          </td>
        </tr>
      ))}
      <TotalRow label={totalLabel} value={section.total} />
    </>
  )
}

export function TotalRow({ label, value, strong }: { label: string; value: string; strong?: boolean }) {
  return (
    <tr className={cx('border-t border-slate-300', strong && 'border-double border-t-4 bg-slate-50')}>
      <td className={cx(td, 'font-semibold')}>{label}</td>
      <td className={cx(tdRight, 'font-semibold')}>
        <Amount value={value} parens />
      </td>
    </tr>
  )
}

export function BalancedBadge({ balanced }: { balanced: boolean }) {
  return balanced ? <Badge tone="green">Balanced</Badge> : <Badge tone="red">Out of balance</Badge>
}

export function GeneratedAt({ at, children }: { at: string; children?: ReactNode }) {
  return (
    <p className="mt-3 text-xs text-slate-500">
      Generated {formatInstant(at)}
      {children}
    </p>
  )
}
