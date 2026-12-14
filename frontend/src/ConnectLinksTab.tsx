import { getJson, send } from './api.ts'
import ConnectLinkRow, { type ConnectLink } from './ConnectLinkRow.tsx'
import { useLoad, useState } from './ui/index.ts'

// A Brand's Connect Links tab (Admins only). A new link works for about an hour, for as many Platform Logins as
// the account owner runs; an Admin can cancel it sooner.
export default function ConnectLinksTab({ brandId }: { brandId: string }) {
  const [links, setLinks] = useState<ConnectLink[]>([])

  const { error, change } = useLoad(() => getJson<ConnectLink[]>(`/api/brands/${brandId}/connect-links`).then((body) => { if (body) setLinks(body) }), [brandId])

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
            <ConnectLinkRow key={link.id} link={link} change={change} />
          ))}
        </tbody>
      </table>
    </div>
  )
}
