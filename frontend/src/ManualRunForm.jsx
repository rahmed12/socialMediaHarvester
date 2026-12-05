import { useEffect, useState } from 'react'
import { getJson, send } from './api.js'

const number = new Intl.NumberFormat('en-US')

// Starting a Manual Run on one scope (`scope`: { handleId }, { brandId } or {}). `platforms` lets the Operator pick
// one Platform ({ key, name } each); with `allPlatforms` they may also pick all of them. The button opens a form
// with an optional Tracking Window Override, the expected cost and the reserve left; queuing it calls `onStarted`.
export default function ManualRunForm({ label, scope, platforms, allPlatforms = false, onStarted = () => {} }) {
  const [open, setOpen] = useState(false)
  const [platform, setPlatform] = useState('')
  const [overrideDays, setOverrideDays] = useState('')
  const [estimates, setEstimates] = useState(null)
  const [message, setMessage] = useState(null)
  const [error, setError] = useState(null)

  const picked = platform || (allPlatforms ? '' : platforms?.[0]?.key ?? '')
  const request = { ...scope }
  if (picked) request.platform = picked
  if (overrideDays !== '') request.overrideDays = Number(overrideDays)
  const query = new URLSearchParams(Object.entries(request).map(([key, value]) => [key, String(value)])).toString()

  useEffect(() => {
    if (!open) return
    setEstimates(null)
    getJson(`/api/manual-runs/estimate?${query}`)
      .then((body) => { if (body) setEstimates(body) })
      .catch((failure) => setError(failure.message))
  }, [open, query])

  const start = (event) => {
    event.preventDefault()
    setError(null)
    send('POST', '/api/manual-runs', request)
      .then((runs) => {
        setMessage(queuedMessage(runs ?? []))
        setOpen(false)
        setOverrideDays('')
        onStarted()
      })
      .catch((failure) => setError(failure.message))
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
          <button type="submit">Queue Manual Run</button>
        </form>
      )}
    </div>
  )
}

// A Manual Run on every active Handle of one switched-on Platform.
export function WholePlatformManualRun({ onStarted }) {
  const [platforms, setPlatforms] = useState([])

  useEffect(() => {
    getJson('/api/platforms')
      .then((body) => setPlatforms((body ?? []).filter((platform) => platform.enabled)))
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

function Estimates({ estimates }) {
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

function describe(estimate) {
  const handles = estimate.handles === 1 ? '1 Handle' : `${estimate.handles} Handles`
  let text = `${estimate.platformName}: ${handles}, expected cost ${number.format(estimate.expectedCost)} units`
  if (estimate.handlesWithoutEstimate > 0) {
    text += ` (${estimate.handlesWithoutEstimate} with no run yet to estimate from)`
  }
  if (estimate.remainingReserve != null) {
    text += `. Reserve left: ${number.format(estimate.remainingReserve)} units;`
      + ` Manual Runs may use ${number.format(estimate.remainingForManualRuns)} more units today.`
  }
  return text
}

function queuedMessage(runs) {
  if (runs.length === 0) return 'No active Handles to run.'
  const count = runs.length === 1 ? '1 Collection Run' : `${runs.length} Collection Runs`
  return `Queued ${count}, ahead of scheduled runs.`
}
