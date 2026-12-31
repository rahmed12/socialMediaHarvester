import { AUTHORIZATION_BADGE_LABELS, AUTHORIZATION_STATE_LABELS } from './authorizations.ts'
import { HANDLE_STATUS_LABELS } from './handles.ts'
import { RUN_STATUS_LABELS } from './runs.ts'

// The chip colours in app.css: green, amber, red, grey.
type Colour = 'ok' | 'warn' | 'bad' | 'muted'

export type ChipKind = 'handle' | 'authorization' | 'authorization badge' | 'run' | 'alert level'

interface Chips {
  labels: Record<string, string>
  colours: Record<string, Colour>
}

// Green while collection works, amber when it needs a look soon or can wait, red when it stopped or is urgent, grey
// when it is neither.
const CHIPS: Record<ChipKind, Chips> = {
  handle: {
    labels: HANDLE_STATUS_LABELS,
    colours: { ACTIVE: 'ok', STOPPED: 'bad', REMOVED: 'muted' },
  },
  authorization: {
    labels: AUTHORIZATION_STATE_LABELS,
    colours: { ACTIVE: 'ok', EXPIRED: 'warn', REVOKED: 'bad', REPLACED: 'muted' },
  },
  'authorization badge': {
    labels: AUTHORIZATION_BADGE_LABELS,
    colours: { AUTHORIZED: 'ok', NEEDS_RECONNECT: 'warn', REVOKED: 'bad' },
  },
  run: {
    labels: RUN_STATUS_LABELS,
    colours: { QUEUED: 'muted', RUNNING: 'muted', COMPLETED: 'ok', PARTIAL: 'warn', FAILED: 'bad' },
  },
  'alert level': {
    labels: { RED: 'Red', YELLOW: 'Yellow' },
    colours: { RED: 'bad', YELLOW: 'warn' },
  },
}

// A Handle's, Authorization's or run's state, or an Alert's level, as a chip coloured by what the state means.
export default function StateChip({ kind, state }: { kind: ChipKind; state: string }) {
  const { labels, colours } = CHIPS[kind]
  return <span className={`chip ${colours[state] ?? 'muted'}`}>{labels[state] ?? state}</span>
}
