import { render, screen } from './ui/testing.ts'
import { expect, test } from 'vitest'
import StateChip, { type ChipKind } from './StateChip.tsx'

// Green (ok) when collection works, amber (warn) when it needs a look soon or can wait, red (bad) when it stopped or is
// urgent, grey (muted) when it is neither good nor bad news.
const COLOURS: [ChipKind, string, string, string][] = [
  ['handle', 'ACTIVE', 'Active', 'ok'],
  ['handle', 'STOPPED', 'Stopped', 'bad'],
  ['handle', 'REMOVED', 'Removed', 'muted'],
  ['authorization', 'ACTIVE', 'Active', 'ok'],
  ['authorization', 'EXPIRED', 'Expired', 'warn'],
  ['authorization', 'REVOKED', 'Revoked', 'bad'],
  ['authorization', 'REPLACED', 'Replaced', 'muted'],
  ['authorization badge', 'AUTHORIZED', 'Authorized', 'ok'],
  ['authorization badge', 'NEEDS_RECONNECT', 'Needs reconnect', 'warn'],
  ['authorization badge', 'REVOKED', 'Revoked', 'bad'],
  ['run', 'QUEUED', 'Queued', 'muted'],
  ['run', 'RUNNING', 'Running', 'muted'],
  ['run', 'COMPLETED', 'Completed', 'ok'],
  ['run', 'PARTIAL', 'Partial', 'warn'],
  ['run', 'FAILED', 'Failed', 'bad'],
  ['alert level', 'RED', 'Red', 'bad'],
  ['alert level', 'YELLOW', 'Yellow', 'warn'],
]

test.each(COLOURS)('a %s in state %s shows "%s" in the %s colour', (kind, state, label, colour) => {
  render(<StateChip kind={kind} state={state} />)

  expect(screen.getByText(label)).toHaveClass('chip', colour)
})

test('a state the app does not know yet shows as it came, in grey', () => {
  render(<StateChip kind="run" state="PAUSED" />)

  expect(screen.getByText('PAUSED')).toHaveClass('chip', 'muted')
})
