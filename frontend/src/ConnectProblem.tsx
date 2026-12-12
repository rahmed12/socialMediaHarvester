import { ApiError, send } from './api.ts'
import { useState } from './ui/index.ts'

// What went wrong on a Connect step, as the Connect screens show it, and the Platform Login the owner may start again.
export interface ConnectFailure {
  message: string
  missingPermissions: string[]
  retry: { linkToken: string; platformKey: string } | null
}

export function connectFailureOf(failure: Error): ConnectFailure {
  const problem = failure instanceof ApiError ? failure.problem : null
  const missing = problem?.missingPermissions
  const retry = problem?.retry as ConnectFailure['retry'] | undefined
  return {
    message: failure.message,
    missingPermissions: Array.isArray(missing) ? missing.map(String) : [],
    retry: retry && typeof retry.linkToken === 'string' && typeof retry.platformKey === 'string' ? retry : null,
  }
}

// Starts the Platform's login and sends the owner to its consent page. The page comes from the backend; anything but
// a web address is refused, so a script address can never run.
export async function startPlatformLogin(linkToken: string, platformKey: string): Promise<void> {
  const answer: { consentPage: string } | null = await send('POST',
    `/api/connect/${encodeURIComponent(linkToken)}/${encodeURIComponent(platformKey)}`)
  if (!answer) return
  const consentPage = new URL(answer.consentPage)
  if (consentPage.protocol !== 'https:' && consentPage.protocol !== 'http:') {
    throw new ApiError('The Platform\'s sign-in page could not be opened. Try again later.', null)
  }
  window.location.assign(consentPage.href)
}

// "Nothing was connected", why, the permissions to grant, and Try again when the same Platform Login may be started
// again.
export function ConnectProblem({ failure }: { failure: ConnectFailure | null }) {
  const [current, setCurrent] = useState<ConnectFailure | null>(null)
  const shown = current ?? failure

  const tryAgain = () => {
    if (!shown?.retry) return
    startPlatformLogin(shown.retry.linkToken, shown.retry.platformKey)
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
      {shown?.retry && <button type="button" className="primary" onClick={tryAgain}>Try again</button>}
    </section>
  )
}
