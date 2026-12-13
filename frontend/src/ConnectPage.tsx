import { getJson } from './api.ts'
import { connectFailureOf, type ConnectFailure } from './connectFailure.ts'
import { rememberConnectLink } from './connectLink.ts'
import { ConnectProblem } from './ConnectProblem.tsx'
import { startPlatformLogin } from './platformLogin.ts'
import { useLoad, useState } from './ui/index.ts'

interface ConnectOffer {
  brandName: string
  platforms: { key: string; name: string }[]
}

// The page a Connect Link opens for an account owner, who is not a user of the app: a Connect button per Platform.
export default function ConnectPage({ linkToken }: { linkToken: string }) {
  const [offer, setOffer] = useState<ConnectOffer | null>(null)
  const [failure, setFailure] = useState<ConnectFailure | null>(null)

  useLoad(() => {
    rememberConnectLink(linkToken)
    return getJson(`/api/connect/${encodeURIComponent(linkToken)}`)
      .then((body: ConnectOffer | null) => { if (body) setOffer(body) })
      .catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }, [linkToken])

  const start = (platformKey: string) => {
    startPlatformLogin(linkToken, platformKey).catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }

  if (failure) {
    return <main className="public"><ConnectProblem failure={failure} /></main>
  }
  return (
    <main className="public">
      <section className="card" aria-labelledby="connect-heading">
        <h1 id="connect-heading">Connect your accounts</h1>
        {offer && (
          <>
            <p>
              Connect the accounts you want to share with {offer.brandName}&apos;s team. You choose which accounts to
              connect after signing in.
            </p>
            {offer.platforms.length === 0 && <p>No Platform can be connected at the moment.</p>}
            {offer.platforms.map((platform) => (
              <p>
                <button type="button" className="primary" onClick={() => start(platform.key)}>
                  Connect {platform.name}
                </button>
              </p>
            ))}
          </>
        )}
      </section>
    </main>
  )
}
