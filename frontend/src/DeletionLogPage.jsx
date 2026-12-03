import { useEffect, useState } from 'react'
import { getJson } from './api.js'

const number = new Intl.NumberFormat('en-US')

const STATUSES = { RUNNING: 'Running', SUCCEEDED: 'Succeeded', FAILED: 'Failed', MISSED: 'Missed' }
const SCOPES = { PLATFORM: 'Every Handle', PLAIN_HANDLES: 'Plain Handles' }
const REASONS = {
  RAW_PAYLOAD_AGE: 'Raw Payload age',
  NORMALIZED_DATA_AGE: 'Normalized data cap',
  PLAIN_HANDLE_AGE: 'Plain Handle cap',
  UNAVAILABLE_POSTS: 'Unavailable Posts',
}

function when(instant) {
  return instant ? new Date(instant).toLocaleString() : '—'
}

// The Deletion Log & purge screen (Admins): the daily purge's last and next run, how each recent due time went, and
// what each purge deleted and why, as row counts only.
export default function DeletionLogPage() {
  const [purges, setPurges] = useState(null)
  const [log, setLog] = useState([])
  const [error, setError] = useState(null)

  useEffect(() => {
    Promise.all([getJson('/api/purges'), getJson('/api/deletion-log')])
      .then(([overview, entries]) => {
        if (overview) setPurges(overview)
        if (entries) setLog(entries)
      })
      .catch((failure) => setError(failure.message))
  }, [])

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
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
