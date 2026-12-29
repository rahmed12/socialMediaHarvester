import { getJson, send } from './api.ts'
import { useEffect, useState } from './ui/index.ts'

const number = new Intl.NumberFormat('en-US')

interface PlatformChoice {
  key: string
  name: string
}

interface Estimate {
  platform: string
  platformName: string
  handles: number
  handlesWithoutEstimate: number
  expectedCost: number
  remainingReserve: number | null
  remainingForManualRuns: number | null
}

type Scope = { handleId?: number; brandId?: number }

interface ManualRunFormProps {
  label: string
  scope: Scope
  platforms?: PlatformChoice[]
  allPlatforms?: boolean
  onStarted?: () => void
}

// `scope` is { handleId }, { brandId } or {} for all. The form shows the expected cost and the reserve left before
// queuing, since a Manual Run spends the Rate Limit held back for it.
export default function ManualRunForm({ label, scope, platforms, allPlatforms = false, onStarted = () => {} }: ManualRunFormProps) {
  const [open, setOpen] = useState(false)
  const [platform, setPlatform] = useState('')
  const [overrideDays, setOverrideDays] = useState('')
  const [estimates, setEstimates] = useState<Estimate[] | null>(null)
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  const picked = platform || (allPlatforms ? '' : platforms?.[0]?.key ?? '')
  const request: Scope & { platform?: string; overrideDays?: number } = { ...scope }
  if (picked) request.platform = picked
  if (overrideDays !== '') request.overrideDays = Number(overrideDays)
  const query = new URLSearchParams(Object.entries(request).map(([key, value]) => [key, String(value)])).toString()

  useEffect(() => {
    if (!open) return
    // A change of Platform or override asks again; an answer to an older request comes too late to show.
    let cancelled = false
    setEstimates(null)
    setError(null)
    getJson<Estimate[]>(`/api/manual-runs/estimate?${query}`)
      .then((body) => { if (!cancelled && body) setEstimates(body) })
      .catch((failure: Error) => { if (!cancelled) setError(failure.message) })
    return () => { cancelled = true }
  }, [open, query])

  const start = (event: SubmitEvent) => {
    event.preventDefault()
    setError(null)
    send<unknown[]>('POST', '/api/manual-runs', request)
      .then((runs) => {
        setMessage(queuedMessage(runs ?? []))
        setOpen(false)
        setOverrideDays('')
        onStarted()
      })
      .catch((failure: Error) => setError(failure.message))
  }

  return (
    <div className="manual-run">
      <button type="button" aria-expanded={open} onClick={() => { setOpen(!open); setMessage(null); setError(null) }}>
        {label}
      </button>
      {message && <p role="status">{message}</p>}
      {error && <p role="alert" className="error">{error}</p>}
      {open && (
        <form aria-label={label} onSubmit={start}>
          {platforms && (
            <label>
              Platform
              <select value={picked} onChange={(event) => setPlatform(event.target.value)}>
                {allPlatforms && <option value="">All its Platforms</option>}
                {platforms.map((candidate) => <option key={candidate.key} value={candidate.key}>{candidate.name}</option>)}
              </select>
            </label>
          )}
          <label>
            Tracking Window Override in days (optional)
            <input type="number" min="1" value={overrideDays} onChange={(event) => setOverrideDays(event.target.value)} />
          </label>
          {estimates ? <Estimates estimates={estimates} /> : <p>Working out the expected cost…</p>}
          <button type="submit" className="primary">Queue Manual Run</button>
        </form>
      )}
    </div>
  )
}

// A Manual Run on every active Handle of one switched-on Platform.
export function WholePlatformManualRun({ onStarted }: { onStarted?: () => void }) {
  const [platforms, setPlatforms] = useState<PlatformChoice[]>([])

  useEffect(() => {
    getJson<(PlatformChoice & { enabled: boolean })[]>('/api/platforms')
      .then((body) =>
        setPlatforms((body ?? []).filter((platform) => platform.enabled)))
      .catch(() => setPlatforms([]))
  }, [])

  if (platforms.length === 0) return null
  return (
    <ManualRunForm
      label="Start Manual Run for a whole Platform"
      scope={{}}
      platforms={platforms}
      onStarted={onStarted}
    />
  )
}

function Estimates({ estimates }: { estimates: Estimate[] }) {
  if (estimates.length === 0) return <p>No active Handles to run.</p>
  return (
    <ul aria-label="Expected cost">
      {estimates.map((estimate) => (
        <li key={estimate.platform}>
          {describe(estimate)}
          {estimate.remainingForManualRuns != null && estimate.expectedCost > estimate.remainingForManualRuns && (
            <span role="note" className="notice">
              {' '}More than is left today: runs that run out end Partial and are queued again for tomorrow.
            </span>
          )}
        </li>
      ))}
    </ul>
  )
}

function describe(estimate: Estimate): string {
  const handles = estimate.handles === 1 ? '1 Handle' : `${estimate.handles} Handles`
  let text = `${estimate.platformName}: ${handles}, expected cost ${number.format(estimate.expectedCost)} units`
  if (estimate.handlesWithoutEstimate > 0) {
    text += ` (${estimate.handlesWithoutEstimate} with no run yet to estimate from)`
  }
  if (estimate.remainingReserve != null) {
    text += `. Reserve left: ${number.format(estimate.remainingReserve)} units;`
      + ` Manual Runs may use ${number.format(estimate.remainingForManualRuns ?? 0)} more units today.`
  }
  return text
}

function queuedMessage(runs: unknown[]): string {
  if (runs.length === 0) return 'No active Handles to run.'
  const count = runs.length === 1 ? '1 Collection Run' : `${runs.length} Collection Runs`
  return `Queued ${count}, ahead of scheduled runs.`
}
