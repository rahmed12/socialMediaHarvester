import { getJson, send } from './api.ts'
import AuthorizationBadge from './AuthorizationBadge.tsx'
import { grantedBy, revokedIn, when } from './authorizations.ts'
import { HandleCharts } from './Charts.tsx'
import ManualRunForm from './ManualRunForm.tsx'
import PostsBrowser from './PostsBrowser.tsx'
import { shown } from './posts.ts'
import { RUN_KIND_LABELS, windowOf } from './runs.ts'
import ScheduleTab from './ScheduleTab.tsx'
import StateChip from './StateChip.tsx'
import { useCallback, useEffect, useState } from './ui/index.ts'

const TABS = ['Runs', 'Posts', 'Charts', 'Schedule', 'Authorization']

interface Handle {
  name: string
  brandId: number
  brandName: string
  platformName: string
  status: string
  authorization?: string | null
}

interface Run {
  id: number
  kind: string
  status: string
  trackingWindowDays: number
  overrideDays?: number | null
  cost?: number | null
  postsCollected?: number | null
  followers?: number | null
  startedAt?: string | null
  endedAt?: string | null
  dueAt?: string | null
}

interface Authorization {
  id: number
  state: string
  grantedByUserId: number | string
  grantedByName: string
  grantedAt: string
  endedAt?: string | null
  lastVerifiedAt?: string | null
  revokesAt?: string | null
  linkBrandName?: string | null
  keptUnderAnotherBrand?: boolean
}

interface HandlePageProps {
  handleId: string | number
  canStartRuns?: boolean
  canSeeRawPayloads?: boolean
  canChangeSchedule?: boolean
}

// One Handle, with its Runs, Posts, Charts, Schedule and Authorization tabs. Operators and Admins (canStartRuns)
// start a Manual Run, which waits in the queue, and restart the Handle when it is a Stopped Handle; Admins (canSeeRawPayloads) see a Post's
// latest Raw Payload, and (canChangeSchedule) edit the Collection Schedule.
export default function HandlePage(
  { handleId, canStartRuns, canSeeRawPayloads = false, canChangeSchedule = false }: HandlePageProps,
) {
  const [handle, setHandle] = useState<Handle | null>(null)
  const [runs, setRuns] = useState<Run[]>([])
  const [authorizations, setAuthorizations] = useState<Authorization[]>([])
  const [tab, setTab] = useState('Runs')
  const [error, setError] = useState<string | null>(null)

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
          <AuthorizationBadge handle={handle} />
        </p>
      )}
      {error && <p role="alert" className="error">{error}</p>}
      {stopped && (
        <p role="note" className="notice">
          <StateChip kind="handle" state="STOPPED" /> {handle.platformName} reported a lasting problem with this
          Handle, so it is not collected. Its history is kept.
          {canStartRuns && <button type="button" className="primary" onClick={restart}>Restart Handle</button>}
        </p>
      )}
      {canStartRuns && !stopped && (
        <ManualRunForm label="Start Manual Run" scope={{ handleId: Number(handleId) }} onStarted={load} />
      )}
      <div role="tablist" aria-label="Handle tabs" className="tabs">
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

function RunsTable({ runs }: { runs: Run[] }) {
  return (
    <table>
      <thead>
        <tr>
          <th>Started</th>
          <th>Ended</th>
          <th>Kind</th>
          <th>Status</th>
          <th>Window</th>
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
            <td><StateChip kind="run" state={run.status} /></td>
            <td>{windowOf(run)}</td>
            <td>{shown(run.cost)}</td>
            <td>{`${shown(run.postsCollected)} Posts, ${shown(run.followers)} followers`}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

// The Handle's Active or Expired Authorization, with the countdown from Expired to Revoked, and the past ones.
function AuthorizationTab({ authorizations }: { authorizations: Authorization[] }) {
  const current = authorizations.find((authorization) => ['ACTIVE', 'EXPIRED'].includes(authorization.state))
  const past = authorizations.filter((authorization) => authorization !== current)
  return (
    <>
      {current ? <CurrentAuthorization authorization={current} /> : <p>No Active Authorization: Public Data only.</p>}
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
                  <td><StateChip kind="authorization" state={authorization.state} /></td>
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

function CurrentAuthorization({ authorization }: { authorization: Authorization }) {
  return (
    <>
      <p>
        <StateChip kind="authorization" state={authorization.state} />: granted {when(authorization.grantedAt)} by{' '}
        {grantedBy(authorization)}.
      </p>
      <p>
        Last verified by a Collection Run:{' '}
        {authorization.lastVerifiedAt ? when(authorization.lastVerifiedAt) : 'not yet'}.
      </p>
      {authorization.state === 'EXPIRED' && (
        <p role="note" className="notice">
          Expired {when(authorization.endedAt)}: the owner's token stopped working, so only Public Data is
          collected. Becomes Revoked {revokedIn(authorization.revokesAt!)} unless the owner reconnects through a new
          Connect Link.
        </p>
      )}
      {authorization.keptUnderAnotherBrand && (
        <p role="note" className="notice">
          Granted through a Connect Link for {authorization.linkBrandName}; the Handle stays under its own Brand.
        </p>
      )}
    </>
  )
}
