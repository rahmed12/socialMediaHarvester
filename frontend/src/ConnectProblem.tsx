import { connectFailureOf, type ConnectFailure } from './connectFailure.ts'
import { rememberedConnectLink } from './connectLink.ts'
import { startPlatformLogin } from './platformLogin.ts'
import { useState } from './ui/index.ts'

// "Nothing was connected", why, the permissions to grant, and Try again when the same Platform Login may be started
// again on the Connect Link this tab opened.
export function ConnectProblem({ failure }: { failure: ConnectFailure | null }) {
  const [current, setCurrent] = useState<ConnectFailure | null>(null)
  const shown = current ?? failure
  const linkToken = rememberedConnectLink()
  const retry = linkToken ? shown?.retry : null

  const tryAgain = () => {
    if (!linkToken || !retry) return
    startPlatformLogin(linkToken, retry.platformKey)
      .catch((again: Error) => setCurrent(connectFailureOf(again)))
  }

  return (
    <section className="card" aria-labelledby="connect-problem-heading">
      <h1 id="connect-problem-heading">Nothing was connected</h1>
      {shown && <p role="alert" className="error">{shown.message}</p>}
      {shown && shown.missingPermissions.length > 0 && (
        <ul>
          {shown.missingPermissions.map((permission) => <li>{permission}</li>)}
        </ul>
      )}
      {retry && <button type="button" className="primary" onClick={tryAgain}>Try again</button>}
    </section>
  )
}
