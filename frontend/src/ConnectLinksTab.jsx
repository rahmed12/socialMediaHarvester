import { useCallback, useEffect, useState } from 'react'
import { getJson, send } from './api.js'

const STATE_LABELS = { USABLE: 'Usable', EXPIRED: 'Expired', CANCELLED: 'Cancelled' }

// A Brand's Connect Links tab (Admins only). A new link works for about an hour, for as many Platform Logins as
// the account owner runs; an Admin can cancel it sooner.
export default function ConnectLinksTab({ brandId }) {
  const [links, setLinks] = useState([])
  const [error, setError] = useState(null)

  const load = useCallback(
    () => getJson(`/api/brands/${brandId}/connect-links`).then((body) => { if (body) setLinks(body) }),
    [brandId],
  )

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  const change = (action) => {
    setError(null)
    return action().then(load).catch((failure) => setError(failure.message))
  }

  return (
    <div role="tabpanel" aria-label="Connect Links">
      {error && <p role="alert" className="error">{error}</p>}
      <p>Send the account owner a Connect Link. They choose the accounts to connect; new ones land under this Brand.</p>
      <button type="button" onClick={() => change(() => send('POST', `/api/brands/${brandId}/connect-links`))}>
        Create Connect Link
      </button>
      <table>
        <thead>
          <tr>
            <th>Link</th>
            <th>Created</th>
            <th>Expires</th>
            <th>State</th>
            <th>Actions</th>
          </tr>
        </thead>
        <tbody>
          {links.map((link) => (
            <tr key={link.id}>
              <td>
                {link.state === 'USABLE'
                  ? <input readOnly aria-label={`Connect Link ${link.id}`} value={window.location.origin + link.path} />
                  : '—'}
              </td>
              <td>{new Date(link.createdAt).toLocaleString()}</td>
              <td>{new Date(link.expiresAt).toLocaleString()}</td>
              <td>{STATE_LABELS[link.state] ?? link.state}</td>
              <td>
                {link.state === 'USABLE' && (
                  <button type="button" onClick={() => change(() => send('DELETE', `/api/connect-links/${link.id}`))}>
                    Cancel link {link.id}
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
