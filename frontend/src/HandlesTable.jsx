import { useState } from 'react'
import { send } from './api.js'

const STATUS_LABELS = { ACTIVE: 'Active', STOPPED: 'Stopped', REMOVED: 'Removed' }

// A table of Handles. Admins (canChange) fix a Handle's name or remove it; `change` runs the call and reloads.
export default function HandlesTable({ handles, showBrand, canChange, change }) {
  return (
    <table>
      <thead>
        <tr>
          <th>Handle</th>
          {showBrand && <th>Brand</th>}
          <th>Platform</th>
          <th>Status</th>
          {canChange && <th>Actions</th>}
        </tr>
      </thead>
      <tbody>
        {handles.map((handle) => (
          <tr key={handle.id}>
            <td>
              <a href={`/handles/${handle.id}`}>{handle.name}</a>
              {handle.authorized && <span className="chip authorized">Authorized</span>}
            </td>
            {showBrand && <td><a href={`/brands/${handle.brandId}`}>{handle.brandName}</a></td>}
            <td>{handle.platformName}</td>
            <td>{STATUS_LABELS[handle.status] ?? handle.status}</td>
            {canChange && <td><HandleActions handle={handle} change={change} /></td>}
          </tr>
        ))}
      </tbody>
    </table>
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
