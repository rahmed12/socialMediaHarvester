import { getJson, send } from './api.ts'
import { useLoad, useState } from './ui/index.ts'

const number = new Intl.NumberFormat('en-US')

const STATUSES: Record<string, string> = { RUNNING: 'Running', SUCCEEDED: 'Succeeded', FAILED: 'Failed', MISSED: 'Missed' }
const SCOPES: Record<string, string> = {
  PLATFORM: 'Every Handle', PLAIN_HANDLES: 'Plain Handles', REVOKED_AUTHORIZATIONS: 'Revoked Authorizations',
  PERSONS_AUTHORIZATIONS: 'One person\'s Authorizations',
}
const REASONS: Record<string, string> = {
  RAW_PAYLOAD_AGE: 'Raw Payload age',
  NORMALIZED_DATA_AGE: 'Normalized data cap',
  PLAIN_HANDLE_AGE: 'Plain Handle cap',
  UNAVAILABLE_POSTS: 'Unavailable Posts',
  WHOLE_PLATFORM_PURGE: 'Whole-Platform purge',
  REVOKED_AUTHORIZATION: 'Revoked Authorization',
  DATA_DELETION_REQUEST: 'Meta Data Deletion Request',
}

interface PurgeRun {
  scheduledFor: string
  status: string
  startedAt: string | null
  endedAt: string | null
  failure: string | null
}

interface PendingPlatformPurge {
  platform: string
  platformName: string
  requestedAt: string
}

interface Purges {
  lastPurge: PurgeRun | null
  nextPurgeAt: string | null
  recentRuns: PurgeRun[]
  pendingPlatformPurges?: PendingPlatformPurge[]
}

interface DeletionLogEntry {
  id: number
  platformName: string
  scope: string
  reason: string
  requestedAt: string | null
  completedAt: string | null
  rawPayloads: number
  posts: number
  metricSnapshots: number
  handleSnapshots: number
  confirmationCode: string | null
}

interface Platform {
  key: string
  name: string
}

function when(instant: string | null | undefined): string {
  return instant ? new Date(instant).toLocaleString() : '—'
}

interface PlatformPurgeFormProps {
  platforms: Platform[]
  onRequest: (platformKey: string, confirmation: string) => Promise<void>
}

// Asks for a whole-Platform purge, which the next daily purge carries out. The button stays disabled until the
// Platform's name is typed exactly; the server checks the same.
function PlatformPurgeForm({ platforms, onRequest }: PlatformPurgeFormProps) {
  const [platformKey, setPlatformKey] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const platform = platforms.find((p) => p.key === platformKey) ?? platforms[0]
  const confirmed = platform !== undefined && confirmation === platform.name

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    if (!confirmed) return
    onRequest(platform.key, confirmation).then(() => setConfirmation(''), () => {})
  }

  return (
    <form aria-label="Purge a whole Platform" onSubmit={submit}>
      <h2>Purge a whole Platform</h2>
      <p>
        Deletes every Post, Metric Snapshot, Handle Snapshot and Raw Payload collected from the Platform at the next
        purge. Handles, Brands and Authorizations stay. This can&apos;t be undone.
      </p>
      <label>
        Platform{' '}
        <select value={platform?.key ?? ''} onChange={(e) => { setPlatformKey(e.target.value); setConfirmation('') }}>
          {platforms.map((p) => <option key={p.key} value={p.key}>{p.name}</option>)}
        </select>
      </label>
      <label>
        Type the Platform&apos;s name to confirm{' '}
        <input value={confirmation} onChange={(e) => setConfirmation(e.target.value)} autoComplete="off" />
      </label>
      <button type="submit" disabled={!confirmed}>Request whole-Platform purge</button>
    </form>
  )
}

// The Deletion Log & purge screen (Admins): the daily purge's last and next run, how each recent due time went, and
// what each purge deleted and why, as row counts only. Admins ask here for a whole-Platform purge.
export default function DeletionLogPage() {
  const [purges, setPurges] = useState<Purges | null>(null)
  const [log, setLog] = useState<DeletionLogEntry[]>([])
  const [platforms, setPlatforms] = useState<Platform[]>([])

  // The Platforms only fill the purge form's list, so failing to read them shows no error.
  const { error, setError } = useLoad(() => Promise.all([
    Promise.all([getJson('/api/purges'), getJson('/api/deletion-log')])
      .then(([overview, entries]: [Purges | null, DeletionLogEntry[] | null]) => {
        if (overview) setPurges(overview)
        if (entries) setLog(entries)
      }),
    getJson('/api/platforms')
      .then((body: Platform[] | null) => { if (body) setPlatforms(body) })
      .catch(() => setPlatforms([])),
  ]), [])

  const requestPurge = (platformKey: string, confirmation: string): Promise<void> => {
    setError(null)
    return send('POST', `/api/platforms/${platformKey}/purges`, { confirmation })
      .then(() => getJson('/api/purges'))
      .then((overview: Purges | null) => { if (overview) setPurges(overview) })
      .catch((failure: Error) => {
        setError(failure.message)
        throw failure
      })
  }

  const pending = purges?.pendingPlatformPurges ?? []

  return (
    <section aria-labelledby="deletion-log-heading">
      <h1 id="deletion-log-heading">Deletion Log &amp; purge</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {purges && (
        <>
          <p>
            Last purge: {purges.lastPurge
              ? `${STATUSES[purges.lastPurge.status]}, started ${when(purges.lastPurge.startedAt)}`
              : 'none yet'}
          </p>
          <p>Next purge: {when(purges.nextPurgeAt)}</p>
          <table aria-label="Recent purges">
            <thead>
              <tr>
                <th>Due</th>
                <th>Status</th>
                <th>Started</th>
                <th>Ended</th>
                <th>Failure</th>
              </tr>
            </thead>
            <tbody>
              {purges.recentRuns.map((run) => (
                <tr key={run.scheduledFor}>
                  <td>{when(run.scheduledFor)}</td>
                  <td>{STATUSES[run.status]}</td>
                  <td>{when(run.startedAt)}</td>
                  <td>{when(run.endedAt)}</td>
                  <td>{run.failure ?? ''}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {pending.length > 0 && (
        <>
          <h2 id="pending-platform-purges-heading">Waiting for the next purge</h2>
          <ul aria-labelledby="pending-platform-purges-heading">
            {pending.map((request) => (
              <li key={request.platform}>
                {request.platformName}: whole-Platform purge requested {when(request.requestedAt)}
              </li>
            ))}
          </ul>
        </>
      )}
      {platforms.length > 0 && <PlatformPurgeForm platforms={platforms} onRequest={requestPurge} />}
      <table aria-label="Deletion Log">
        <thead>
          <tr>
            <th>Platform</th>
            <th>Scope</th>
            <th>Reason</th>
            <th>Requested</th>
            <th>Completed</th>
            <th>Raw Payloads</th>
            <th>Posts</th>
            <th>Metric Snapshots</th>
            <th>Handle Snapshots</th>
            <th>Confirmation code</th>
          </tr>
        </thead>
        <tbody>
          {log.map((entry) => (
            <tr key={entry.id}>
              <td>{entry.platformName}</td>
              <td>{SCOPES[entry.scope] ?? entry.scope}</td>
              <td>{REASONS[entry.reason] ?? entry.reason}</td>
              <td>{when(entry.requestedAt)}</td>
              <td>{when(entry.completedAt)}</td>
              <td>{number.format(entry.rawPayloads)}</td>
              <td>{number.format(entry.posts)}</td>
              <td>{number.format(entry.metricSnapshots)}</td>
              <td>{number.format(entry.handleSnapshots)}</td>
              <td>{entry.confirmationCode ?? ''}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
