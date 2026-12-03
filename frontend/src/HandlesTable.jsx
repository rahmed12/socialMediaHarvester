import { useState } from 'react'
import { send } from './api.js'
import AuthorizationBadge from './AuthorizationBadge.jsx'
import ManualRunForm from './ManualRunForm.jsx'

const STATUS_LABELS = { ACTIVE: 'Active', STOPPED: 'Stopped', REMOVED: 'Removed' }

// A table of Handles. Admins (canChange) fix a Handle's name or remove it; Operators and Admins (canRestart) restart
// a Stopped Handle and, where the table offers it (canStartRuns), start a Manual Run on an active one. `change` runs
// the call and reloads. Each Handle shows its Authorization badge; "Needs reconnect only" keeps the Handles whose
// Authorization is Expired.
export default function HandlesTable({ handles, showBrand, canChange, canRestart, canStartRuns = false, change }) {
  const [needsReconnectOnly, setNeedsReconnectOnly] = useState(false)
  const shownHandles = needsReconnectOnly
    ? handles.filter((handle) => handle.authorization === 'NEEDS_RECONNECT')
    : handles
  return (
    <>
      <label>
        <input
          type="checkbox"
          checked={needsReconnectOnly}
          onChange={(event) => setNeedsReconnectOnly(event.target.checked)}
        />
        Needs reconnect only
      </label>
      <table>
        <thead>
          <tr>
            <th>Handle</th>
            {showBrand && <th>Brand</th>}
            <th>Platform</th>
            <th>Status</th>
            {canStartRuns && <th>Manual Run</th>}
            {canChange && <th>Actions</th>}
          </tr>
        </thead>
        <tbody>
          {shownHandles.map((handle) => (
            <tr key={handle.id}>
              <td>
                <a href={`/handles/${handle.id}`}>{handle.name}</a>
                <AuthorizationBadge handle={handle} />
              </td>
              {showBrand && <td><a href={`/brands/${handle.brandId}`}>{handle.brandName}</a></td>}
              <td>{handle.platformName}</td>
              <td><HandleStatus handle={handle} canRestart={canRestart} change={change} /></td>
              {canStartRuns && (
                <td>
                  {handle.status === 'ACTIVE' && (
                    <ManualRunForm label={`Run ${handle.name}`} scope={{ handleId: handle.id }} />
                  )}
                </td>
              )}
              {canChange && <td><HandleActions handle={handle} change={change} /></td>}
            </tr>
          ))}
        </tbody>
      </table>
    </>
  )
}

function HandleStatus({ handle, canRestart, change }) {
  if (handle.status !== 'STOPPED') return STATUS_LABELS[handle.status] ?? handle.status
  return (
    <>
      <span className="chip problem">{STATUS_LABELS.STOPPED}</span>
      {canRestart && (
        <button type="button" onClick={() => change(() => send('POST', `/api/handles/${handle.id}/restart`))}>
          Restart {handle.name}
        </button>
      )}
    </>
  )
}

function HandleActions({ handle, change }) {
  const [name, setName] = useState(handle.name)

  const fixName = (event) => {
    event.preventDefault()
    change(() => send('PUT', `/api/handles/${handle.id}/name`, { name }))
  }

  return (
    <>
      <form aria-label={`Fix name of ${handle.name}`} onSubmit={fixName}>
        <label>New name <input value={name} onChange={(e) => setName(e.target.value)} required /></label>
        <button type="submit">Fix name</button>
      </form>
      <button type="button" onClick={() => change(() => send('DELETE', `/api/handles/${handle.id}`))}>
        Remove {handle.name}
      </button>
    </>
  )
}
