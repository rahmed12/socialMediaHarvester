import { getJson, send } from './api.ts'
import { ConnectProblem, connectFailureOf, type ConnectFailure } from './ConnectProblem.tsx'
import { useEffect, useState } from './ui/index.ts'
import { Link } from './ui/router.tsx'

interface GrantableAccounts {
  platformName: string
  grantedBy: string
  accounts: { accountId: string; name: string }[]
}

interface ConnectedAccounts {
  platformName: string
  connected: string[]
  linkToken: string
}

// Where the server sends an account owner back from the Platform: they tick the accounts to connect; each becomes
// an Authorization, the others store nothing.
export default function ConnectAccountsPage() {
  const [grant, setGrant] = useState<GrantableAccounts | null>(null)
  const [picked, setPicked] = useState<string[]>([])
  const [done, setDone] = useState<ConnectedAccounts | null>(null)
  const [failure, setFailure] = useState<ConnectFailure | null>(null)

  useEffect(() => {
    getJson('/api/connect/accounts')
      .then((body: GrantableAccounts | null) => { if (body) setGrant(body) })
      .catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }, [])

  const toggle = (accountId: string) => setPicked(picked.includes(accountId)
    ? picked.filter((id) => id !== accountId)
    : [...picked, accountId])

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    send('POST', '/api/connect/accounts', { accountIds: picked })
      .then((body: ConnectedAccounts | null) => { if (body) setDone(body) })
      .catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }

  if (failure) {
    return <main className="public"><ConnectProblem failure={failure} /></main>
  }
  if (done) {
    return (
      <main className="public">
        <section className="card" aria-labelledby="connect-done-heading">
          <h1 id="connect-done-heading">
            {done.connected.length === 0 ? 'Nothing was connected' : `${done.platformName} accounts connected`}
          </h1>
          {done.connected.length > 0 && <ul>{done.connected.map((name) => <li>{name}</li>)}</ul>}
          <p>
            <Link to={`/connect/${encodeURIComponent(done.linkToken)}`}>Connect accounts on another Platform</Link>
          </p>
        </section>
      </main>
    )
  }
  return (
    <main className="public">
      <form className="card" aria-labelledby="connect-accounts-heading" onSubmit={submit}>
        <h1 id="connect-accounts-heading">
          {grant ? `Choose ${grant.platformName} accounts to connect` : 'Choose accounts to connect'}
        </h1>
        {grant && (
          <>
            <p>Signed in as {grant.grantedBy}. Only the accounts you tick are connected.</p>
            {grant.accounts.length === 0 && <p>This account manages nothing that can be connected.</p>}
            {grant.accounts.map((account) => (
              <label>
                <input type="checkbox" checked={picked.includes(account.accountId)}
                  onChange={() => toggle(account.accountId)} />
                {' '}{account.name}
              </label>
            ))}
            <button type="submit" className="primary">Connect the ticked accounts</button>
          </>
        )}
      </form>
    </main>
  )
}
