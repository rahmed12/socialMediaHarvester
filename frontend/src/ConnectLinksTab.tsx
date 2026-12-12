import { getJson, send } from './api.ts'
import { useCallback, useEffect, useState } from './ui/index.ts'

interface ConnectLink {
  id: number
  path: string
  createdAt: string
  expiresAt: string
  state: string
}

const STATE_LABELS: Record<string, string> = { USABLE: 'Usable', EXPIRED: 'Expired', CANCELLED: 'Cancelled' }

// A Brand's Connect Links tab (Admins only). A new link works for about an hour, for as many Platform Logins as
// the account owner runs; an Admin can cancel it sooner.
export default function ConnectLinksTab({ brandId }: { brandId: string }) {
  const [links, setLinks] = useState<ConnectLink[]>([])
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(
    () => getJson(`/api/brands/${brandId}/connect-links`).then((body) => { if (body) setLinks(body) }),
    [brandId],
  )

  useEffect(() => {
    load().catch((failure: Error) => setError(failure.message))
  }, [load])

  const change = (action: () => Promise<unknown>) => {
    setError(null)
    return action().then(load).catch((failure: Error) => setError(failure.message))
  }

  return (
    <div role="tabpanel" aria-label="Connect Links">
      {error && <p role="alert" className="error">{error}</p>}
      <p>Send the account owner a Connect Link. They choose the accounts to connect; new ones land under this Brand.</p>
      <button
        type="button"
        className="primary"
        onClick={() => change(() => send('POST', `/api/brands/${brandId}/connect-links`))}
      >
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
