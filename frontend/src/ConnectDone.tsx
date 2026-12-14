import { rememberedConnectLink } from './connectLink.ts'
import { connectLinkPath } from './paths.ts'
import { Link } from './ui/router.tsx'

// What the owner's pick connected, as the answer to the pick says; nothing keeps it for a reload.
export interface AuthorizedHandles {
  platformName: string
  connected: string[]
}

// What the owner's pick connected, and the way back to the Connect Link this tab opened.
export function ConnectDone({ done }: { done: AuthorizedHandles }) {
  const linkToken = rememberedConnectLink()

  return (
    <section className="card" aria-labelledby="connect-done-heading">
      <h1 id="connect-done-heading">
        {done.connected.length === 0 ? 'Nothing was connected' : `${done.platformName} accounts connected`}
      </h1>
      {done.connected.length > 0 && <ul>{done.connected.map((name) => <li>{name}</li>)}</ul>}
      {linkToken && (
        <p>
          <Link to={connectLinkPath(linkToken)}>Connect accounts on another Platform</Link>
        </p>
      )}
    </section>
  )
}
