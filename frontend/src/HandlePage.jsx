import { useEffect, useState } from 'react'
import { getJson } from './api.js'

const STATE_LABELS = { ACTIVE: 'Active', EXPIRED: 'Expired', REVOKED: 'Revoked', REPLACED: 'Replaced' }

// One Handle, with its Authorization tab: the current Authorization, who granted it and when, and past ones.
export default function HandlePage({ handleId }) {
  const [handle, setHandle] = useState(null)
  const [authorizations, setAuthorizations] = useState([])
  const [error, setError] = useState(null)

  useEffect(() => {
    Promise.all([
      getJson(`/api/handles/${handleId}`).then((body) => { if (body) setHandle(body) }),
      getJson(`/api/handles/${handleId}/authorizations`).then((body) => { if (body) setAuthorizations(body) }),
    ]).catch((failure) => setError(failure.message))
  }, [handleId])

  const active = authorizations.find((authorization) => authorization.state === 'ACTIVE')
  const past = authorizations.filter((authorization) => authorization !== active)

  return (
    <section aria-labelledby="handle-heading">
      <h1 id="handle-heading">{handle ? handle.name : 'Handle'}</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {handle && (
        <p>
          {handle.platformName} Handle of <a href={`/brands/${handle.brandId}`}>{handle.brandName}</a>
          {handle.authorized && <span className="chip authorized">Authorized</span>}
        </p>
      )}
      <div role="tablist" aria-label="Handle tabs">
        <button type="button" role="tab" aria-selected="true">Authorization</button>
      </div>
      <div role="tabpanel" aria-label="Authorization">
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
                    <td>{STATE_LABELS[authorization.state] ?? authorization.state}</td>
                    <td>{when(authorization.grantedAt)}</td>
                    <td>{grantedBy(authorization)}</td>
                    <td>{when(authorization.endedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </>
        )}
      </div>
    </section>
  )
}

function CurrentAuthorization({ authorization }) {
  return (
    <>
      <p>
        <strong>{STATE_LABELS[authorization.state]}</strong>: granted {when(authorization.grantedAt)} by{' '}
        {grantedBy(authorization)}.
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
