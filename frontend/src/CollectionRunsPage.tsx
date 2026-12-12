import { getJson } from './api.ts'
import { WholePlatformManualRun } from './ManualRunForm.tsx'
import { shown } from './posts.ts'
import { RUN_KIND_LABELS, windowOf } from './runs.ts'
import StateChip from './StateChip.tsx'
import { useCallback, useEffect, useState } from './ui/index.ts'

interface Run {
  id: number
  handleId: number
  handleName: string
  brandId: number
  brandName: string
  platformName: string
  kind: string
  status: string
  trackingWindowDays: number
  overrideDays: number | null
  cost: number | null
  postsCollected: number | null
  dueAt: string | null
  startedAt: string | null
  endedAt: string | null
}

interface Runs {
  queued: Run[]
  recent: Run[]
}

// The Collection Runs screen (Operators and Admins): the queue in the order runs will start, Manual Runs first, and
// the latest runs that started. Operators start a Manual Run on a whole Platform here too.
export default function CollectionRunsPage() {
  const [runs, setRuns] = useState<Runs | null>(null)
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => getJson('/api/collection-runs')
    .then((body: Runs | null) => { if (body) setRuns(body) })
    .catch((failure: Error) => setError(failure.message)), [])

  useEffect(() => {
    load()
  }, [load])

  return (
    <section aria-labelledby="collection-runs-heading">
      <h1 id="collection-runs-heading">Collection Runs</h1>
      {error && <p role="alert" className="error">{error}</p>}
      <WholePlatformManualRun onStarted={load} />
      <button type="button" onClick={load}>Refresh</button>
      {runs && (
        <>
          <h2 id="queue-heading">Queue</h2>
          {runs.queued.length === 0
            ? <p>No runs waiting.</p>
            : <RunsTable labelledBy="queue-heading" runs={runs.queued} queued />}
          <h2 id="recent-heading">Recent runs</h2>
          {runs.recent.length === 0
            ? <p>No runs yet.</p>
            : <RunsTable labelledBy="recent-heading" runs={runs.recent} />}
        </>
      )}
    </section>
  )
}

function RunsTable({ labelledBy, runs, queued = false }: { labelledBy: string; runs: Run[]; queued?: boolean }) {
  return (
    <table aria-labelledby={labelledBy}>
      <thead>
        <tr>
          <th>Handle</th>
          <th>Brand</th>
          <th>Platform</th>
          <th>Kind</th>
          <th>Status</th>
          <th>Window</th>
          <th>{queued ? 'Due' : 'Started'}</th>
          {!queued && <th>Ended</th>}
          {!queued && <th>Cost</th>}
          {!queued && <th>Posts</th>}
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id}>
            <td><a href={`/handles/${run.handleId}`}>{run.handleName}</a></td>
            <td><a href={`/brands/${run.brandId}`}>{run.brandName}</a></td>
            <td>{run.platformName}</td>
            <td>{RUN_KIND_LABELS[run.kind] ?? run.kind}</td>
            <td><StateChip kind="run" state={run.status} /></td>
            <td>{windowOf(run)}</td>
            <td>{when(queued ? run.dueAt : run.startedAt)}</td>
            {!queued && <td>{when(run.endedAt)}</td>}
            {!queued && <td>{shown(run.cost)}</td>}
            {!queued && <td>{shown(run.postsCollected)}</td>}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function when(instant: string | null): string {
  return instant ? new Date(instant).toLocaleString() : '—'
}
