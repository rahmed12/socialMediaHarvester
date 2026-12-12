import { ApiError, send } from './api.ts'
import { useState } from './ui/index.ts'

// What went wrong on a Connect step, as the Connect screens show it, and the Platform Login the owner may start again.
export interface ConnectFailure {
  message: string
  missingPermissions: string[]
  retry: { platformKey: string } | null
}

// The Connect Link this tab opened, from its own address: the server never sends its token back, so the pages the
// owner reaches after the Platform find their way back to the link here. Only for this tab, and gone when it closes.
const CONNECT_LINK = 'connectLinkToken'

export function rememberConnectLink(linkToken: string): void {
  window.sessionStorage.setItem(CONNECT_LINK, linkToken)
}

export function rememberedConnectLink(): string | null {
  return window.sessionStorage.getItem(CONNECT_LINK)
}

export function connectFailureOf(failure: Error): ConnectFailure {
  const problem = failure instanceof ApiError ? failure.problem : null
  const missing = problem?.missingPermissions
  const retry = problem?.retry as ConnectFailure['retry'] | undefined
  return {
    message: failure.message,
    missingPermissions: Array.isArray(missing) ? missing.map(String) : [],
    retry: retry && typeof retry.platformKey === 'string' ? { platformKey: retry.platformKey } : null,
  }
}

// Starts the Platform Login and sends the owner to its consent page. The page comes from the backend; anything but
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
