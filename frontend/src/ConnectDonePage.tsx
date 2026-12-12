import { getJson } from './api.ts'
import { ConnectProblem, connectFailureOf, rememberedConnectLink, type ConnectFailure } from './ConnectProblem.tsx'
import { useEffect, useState } from './ui/index.ts'
import { Link } from './ui/router.tsx'

interface ConnectedAccounts {
  platformName: string
  connected: string[]
}

// What the owner's pick connected, kept in their server session so a reload still shows it, and the way back to the
// Connect Link this tab opened.
export default function ConnectDonePage() {
  const [done, setDone] = useState<ConnectedAccounts | null>(null)
  const [failure, setFailure] = useState<ConnectFailure | null>(null)
  const linkToken = rememberedConnectLink()

  useEffect(() => {
    getJson('/api/connect/done')
      .then((body: ConnectedAccounts | null) => { if (body) setDone(body) })
      .catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }, [])

  if (failure) {
    return <main className="public"><ConnectProblem failure={failure} /></main>
  }
  return (
    <main className="public">
      <section className="card" aria-labelledby="connect-done-heading">
        <h1 id="connect-done-heading">
          {!done ? 'Connected accounts'
            : done.connected.length === 0 ? 'Nothing was connected' : `${done.platformName} accounts connected`}
        </h1>
        {done && done.connected.length > 0 && <ul>{done.connected.map((name) => <li>{name}</li>)}</ul>}
        {done && linkToken && (
          <p>
            <Link to={`/connect/${encodeURIComponent(linkToken)}`}>Connect accounts on another Platform</Link>
          </p>
        )}
      </section>
    </main>
  )
}
