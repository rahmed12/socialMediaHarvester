import { useCallback, useEffect, useState } from 'react'
import { getJson, send } from './api.js'
import { HandleCharts } from './Charts.jsx'
import ScheduleTab from './ScheduleTab.jsx'
import PostsBrowser from './PostsBrowser.jsx'
import { shown } from './posts.js'

const RUN_STATUS_LABELS = {
  QUEUED: 'Queued', RUNNING: 'Running', COMPLETED: 'Completed', PARTIAL: 'Partial', FAILED: 'Failed',
}
const RUN_KIND_LABELS = { SCHEDULED: 'Scheduled', MANUAL: 'Manual' }
const AUTHORIZATION_STATE_LABELS = { ACTIVE: 'Active', EXPIRED: 'Expired', REVOKED: 'Revoked', REPLACED: 'Replaced' }
const TABS = ['Runs', 'Posts', 'Charts', 'Schedule', 'Authorization']

// One Handle, with its Runs, Posts, Charts, Schedule and Authorization tabs. Operators and Admins (canStartRuns)
// start a Manual Run, and restart the Handle when it is a Stopped Handle; Admins (canSeeRawPayloads) see a Post's
// latest Raw Payload, and (canChangeSchedule) edit the Collection Schedule.
export default function HandlePage({ handleId, canStartRuns, canSeeRawPayloads = false, canChangeSchedule = false }) {
  const [handle, setHandle] = useState(null)
  const [runs, setRuns] = useState([])
  const [authorizations, setAuthorizations] = useState([])
  const [tab, setTab] = useState('Runs')
  const [running, setRunning] = useState(false)
  const [error, setError] = useState(null)

  const load = useCallback(() => Promise.all([
    getJson(`/api/handles/${handleId}`).then((body) => { if (body) setHandle(body) }),
    getJson(`/api/handles/${handleId}/runs`).then((body) => { if (body) setRuns(body) }),
  ]), [handleId])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  // Authorizations are read when their tab is opened.
  useEffect(() => {
    if (tab !== 'Authorization') return
    getJson(`/api/handles/${handleId}/authorizations`)
      .then((body) => { if (body) setAuthorizations(body) })
      .catch((failure) => setError(failure.message))
  }, [handleId, tab])

  // The server answers once the run has ended.
  const startManualRun = () => {
    setError(null)
    setRunning(true)
    send('POST', `/api/handles/${handleId}/runs`)
      .then(load)
      .catch((failure) => setError(failure.message))
      .finally(() => setRunning(false))
  }

  const restart = () => {
    setError(null)
    send('POST', `/api/handles/${handleId}/restart`)
      .then(load)
      .catch((failure) => setError(failure.message))
  }

  const stopped = handle?.status === 'STOPPED'

  return (
    <section aria-labelledby="handle-heading">
      <h1 id="handle-heading">{handle ? handle.name : 'Handle'}</h1>
      {handle && (
        <p>
          {handle.platformName} Handle of <a href={`/brands/${handle.brandId}`}>{handle.brandName}</a>
          {handle.authorized && <span className="chip authorized">Authorized</span>}
        </p>
      )}
      {error && <p role="alert" className="error">{error}</p>}
      {stopped && (
        <p role="note" className="notice">
          <span className="chip problem">Stopped</span> {handle.platformName} reported a lasting problem with this
          Handle, so it is not collected. Its history is kept.
          {canStartRuns && <button type="button" onClick={restart}>Restart Handle</button>}
        </p>
      )}
      {canStartRuns && !stopped && (
        <button type="button" onClick={startManualRun} disabled={running}>
          {running ? 'Collecting…' : 'Start Manual Run'}
        </button>
      )}
      <div role="tablist" aria-label="Handle tabs">
        {TABS.map((name) => (
          <button key={name} type="button" role="tab" aria-selected={tab === name} onClick={() => setTab(name)}>
            {name}
          </button>
        ))}
      </div>
      <div role="tabpanel" aria-label={tab}>
        {tab === 'Runs' && <RunsTable runs={runs} />}
        {tab === 'Posts' && <PostsBrowser handleId={handleId} canSeeRawPayloads={canSeeRawPayloads} />}
        {tab === 'Charts' && <HandleCharts handleId={handleId} />}
        {tab === 'Schedule' && <ScheduleTab handleId={handleId} canChange={canChangeSchedule} />}
        {tab === 'Authorization' && <AuthorizationTab authorizations={authorizations} />}
      </div>
    </section>
  )
}

function RunsTable({ runs }) {
  return (
    <table>
      <thead>
        <tr>
          <th>Started</th>
          <th>Ended</th>
          <th>Kind</th>
          <th>Status</th>
          <th>Cost</th>
          <th>Collected</th>
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id}>
            <td>{run.startedAt ?? `Waiting, due ${run.dueAt}`}</td>
            <td>{shown(run.endedAt)}</td>
            <td>{RUN_KIND_LABELS[run.kind] ?? run.kind}</td>
            <td>{RUN_STATUS_LABELS[run.status] ?? run.status}</td>
            <td>{shown(run.cost)}</td>
            <td>{`${shown(run.postsCollected)} Posts, ${shown(run.followers)} followers`}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function AuthorizationTab({ authorizations }) {
  const active = authorizations.find((authorization) => authorization.state === 'ACTIVE')
  const past = authorizations.filter((authorization) => authorization !== active)
  return (
    <>
      {active ? <CurrentAuthorization authorization={active} /> : <p>No Active Authorization: Public Data only.</p>}
      {past.length > 0 && (
        <>
          <h2>Past Authorizations</h2>
          <table>
            <thead>
              <tr><th>State</th><th>Granted</th><th>Granted by</th><th>Ended</th></tr>
            </thead>
            <tbody>
              {past.map((authorization) => (
                <tr key={authorization.id}>
                  <td>{AUTHORIZATION_STATE_LABELS[authorization.state] ?? authorization.state}</td>
                  <td>{when(authorization.grantedAt)}</td>
                  <td>{grantedBy(authorization)}</td>
                  <td>{when(authorization.endedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </>
  )
}

function CurrentAuthorization({ authorization }) {
  return (
    <>
      <p>
        <strong>{AUTHORIZATION_STATE_LABELS[authorization.state]}</strong>: granted {when(authorization.grantedAt)} by{' '}
        {grantedBy(authorization)}.
      </p>
      <p>
        Last verified by a Collection Run:{' '}
        {authorization.lastVerifiedAt ? when(authorization.lastVerifiedAt) : 'not yet'}.
      </p>
      {authorization.keptUnderAnotherBrand && (
        <p role="note" className="notice">
          Granted through a Connect Link for {authorization.linkBrandName}; the Handle stays under its own Brand.
        </p>
      )}
    </>
  )
}

function grantedBy(authorization) {
  return `${authorization.grantedByName} (${authorization.grantedByUserId})`
}

function when(instant) {
  return instant ? new Date(instant).toLocaleString() : '—'
}
