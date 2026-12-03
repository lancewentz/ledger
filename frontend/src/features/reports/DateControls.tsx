import { useState, type FormEvent } from 'react'

import { Button, Field, Input } from '../../components/ui'

/** One "as of" date; blank means today. */
export function AsOfDate({ value, onChange }: { value: string; onChange: (asOf: string) => void }) {
  const [draft, setDraft] = useState(value)
  return (
    <form
      className="mb-4 flex flex-wrap items-end gap-3"
      onSubmit={(e) => {
        e.preventDefault()
        onChange(draft)
      }}
    >
      <Field label="As of" htmlFor="as-of">
        <Input id="as-of" type="date" value={draft} onChange={(e) => setDraft(e.target.value)} className="w-44" />
      </Field>
      <Button type="submit">Show</Button>
      {value && (
        <Button
          variant="ghost"
          onClick={() => {
            setDraft('')
            onChange('')
          }}
        >
          Today
        </Button>
      )}
    </form>
  )
}

/** A from–to range; blank ends are open. */
export function DateRange({
  from,
  to,
  onChange,
  fromHint,
  toHint,
  presets,
}: {
  from: string
  to: string
  onChange: (range: { from: string; to: string }) => void
  fromHint?: string
  toHint?: string
  presets?: { label: string; from: string; to: string }[]
}) {
  const [draft, setDraft] = useState({ from, to })
  function submit(e: FormEvent) {
    e.preventDefault()
    onChange(draft)
  }
  return (
    <form className="mb-4 flex flex-wrap items-end gap-3" onSubmit={submit}>
      <Field label="From" htmlFor="range-from" hint={fromHint}>
        <Input
          id="range-from"
          type="date"
          value={draft.from}
          onChange={(e) => setDraft({ ...draft, from: e.target.value })}
          className="w-44"
        />
      </Field>
      <Field label="To" htmlFor="range-to" hint={toHint}>
        <Input
          id="range-to"
          type="date"
          value={draft.to}
          onChange={(e) => setDraft({ ...draft, to: e.target.value })}
          className="w-44"
        />
      </Field>
      <div className="flex gap-2 self-center pt-1">
        <Button type="submit">Show</Button>
        {presets?.map((p) => (
          <Button
            key={p.label}
            variant="ghost"
            onClick={() => {
              setDraft({ from: p.from, to: p.to })
              onChange({ from: p.from, to: p.to })
            }}
          >
            {p.label}
          </Button>
        ))}
      </div>
    </form>
  )
}
