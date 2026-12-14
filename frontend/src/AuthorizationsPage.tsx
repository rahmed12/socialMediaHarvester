import { getJson, send } from './api.ts'
import { grantedBy, revokedIn, when } from './authorizations.ts'
import StateChip from './StateChip.tsx'
import ConnectLinkRow, { type ConnectLink } from './ConnectLinkRow.tsx'
import { useLoad, useState } from './ui/index.ts'
import { Link } from './ui/router.tsx'
import { brandPath, handlePath } from './paths.ts'

interface Authorization {
  id: number
  handleId: number
  handleName: string
  brandId: number
  brandName: string
  platformName: string
  state: string
  grantedByUserId: number | string
  grantedByName: string
  grantedAt: string
  endedAt: string | null
  revokedAt: string | null
  revokesAt: string | null
  canTurnBackOn?: boolean
}

interface BrandConnectLink extends ConnectLink {
  brandId: number
  brandName: string
}

// The Authorizations & Connect Links screen (Admins only): every Authorization, with Disconnect for an Active or
// Expired one (Revoked: tokens wiped and revoked at the Platform; on Meta, the token is kept), Turn back on for a
// Revoked one that kept its token, and every Brand's Connect Links. A Handle whose Authorization is Expired is
// reconnected through a new Connect Link from its Brand's Connect Links tab.
export default function AuthorizationsPage() {
  const [authorizations, setAuthorizations] = useState<Authorization[]>([])
  const [links, setLinks] = useState<BrandConnectLink[]>([])

  const { error, change } = useLoad(() => Promise.all([
    getJson<Authorization[]>('/api/authorizations').then((body) => { if (body) setAuthorizations(body) }),
    getJson<BrandConnectLink[]>('/api/connect-links').then((body) => { if (body) setLinks(body) }),
  ]), [])

  return (
    <section aria-labelledby="authorizations-heading">
      <h1 id="authorizations-heading">Authorizations &amp; Connect Links</h1>
      {error && <p role="alert" className="error">{error}</p>}
      <h2 id="authorizations-table">Authorizations</h2>
      <table aria-labelledby="authorizations-table">
        <thead>
          <tr>
            <th>Handle</th>
            <th>Brand</th>
            <th>Platform</th>
            <th>State</th>
            <th>Granted</th>
            <th>Granted by</th>
            <th>Ended</th>
            <th>Actions</th>
          </tr>
        </thead>
        <tbody>
          {authorizations.map((authorization) => (
            <tr key={authorization.id}>
              <td><Link to={handlePath(authorization.handleId)}>{authorization.handleName}</Link></td>
              <td><Link to={brandPath(authorization.brandId)}>{authorization.brandName}</Link></td>
              <td>{authorization.platformName}</td>
              <td><StateChip kind="authorization" state={authorization.state} /></td>
              <td>{when(authorization.grantedAt)}</td>
              <td>{grantedBy(authorization)}</td>
              <td><Ending authorization={authorization} /></td>
              <td>
                {['ACTIVE', 'EXPIRED'].includes(authorization.state) && (
                  <button
                    type="button"
                    onClick={() => change(() => send('POST', `/api/authorizations/${authorization.id}/disconnection`))}
                  >
                    Disconnect {authorization.handleName}
                  </button>
                )}
                {authorization.canTurnBackOn && (
                  <button
                    type="button"
                    onClick={() => change(() => send('POST', `/api/authorizations/${authorization.id}/reactivation`))}
                  >
                    Turn {authorization.handleName} back on
                  </button>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <h2 id="connect-links-table">Connect Links</h2>
      <table aria-labelledby="connect-links-table">
        <thead>
          <tr>
            <th>Brand</th>
            <th>Link</th>
            <th>Created</th>
            <th>Expires</th>
            <th>State</th>
            <th>Actions</th>
          </tr>
        </thead>
        <tbody>
          {links.map((link) => (
            <ConnectLinkRow
              key={link.id}
              link={link}
              brand={<Link to={brandPath(link.brandId)}>{link.brandName}</Link>}
              change={change}
            />
          ))}
        </tbody>
      </table>
    </section>
  )
}

// When it ended, and for an Expired one, when it becomes Revoked (an Expired one always has revokesAt).
function Ending({ authorization }: { authorization: Authorization }) {
  const { state, revokesAt } = authorization
  if (state === 'EXPIRED' && revokesAt) {
    return `Expired ${when(authorization.endedAt)}; Revoked ${revokedIn(revokesAt)} unless reconnected`
  }
  if (authorization.state === 'REVOKED') {
    return `Revoked ${when(authorization.revokedAt)}`
  }
  return when(authorization.endedAt)
}
