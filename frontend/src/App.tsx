import { useLoad, useState, type Child } from './ui/index.ts'
import { Link, matchRoute, navigate, useLocation, type Params } from './ui/router.tsx'
import { getJson, signOut, wordingOf } from './api.ts'
import {
  CONNECT_ACCOUNTS_PATH, CONNECT_PROBLEM_PATH, isId, SIGN_IN_PATH, SIGNED_OUT_PATH, START_PATH,
} from './paths.ts'
import SignInPage from './SignInPage.tsx'
import ConnectPage from './ConnectPage.tsx'
import ConnectAccountsPage from './ConnectAccountsPage.tsx'
import ConnectProblemPage from './ConnectProblemPage.tsx'
import DataDeletionStatusPage from './DataDeletionStatusPage.tsx'
import Sidebar from './Sidebar.tsx'
import { PAGES, type Can } from './pages.tsx'
import type { Permission } from './permissions.ts'

// /api/me's answer: who is signed in, by username, and the permissions their role has.
interface Account {
  username: string
  permissions: Permission[]
}

export const ACCOUNT_NOT_LOADED = 'Could not load your account. Try reloading the page.'
export const SIGN_OUT_FAILED = 'Could not sign out. Try again.'
export const NOT_AVAILABLE_TO_ROLE = 'Not available to your role'

interface CurrentUser {
  username: string
  can: Can
}

interface PublicRoute {
  path: string
  render(params: Params): Child
}

// The pages for people who are not signed in. The fixed Connect pages the Platform sends account owners back to
// come before /connect/:linkToken, which would match them too.
const PUBLIC_PAGES: PublicRoute[] = [
  { path: SIGN_IN_PATH, render: () => <SignInPage /> },
  { path: CONNECT_ACCOUNTS_PATH, render: () => <ConnectAccountsPage /> },
  { path: CONNECT_PROBLEM_PATH, render: () => <ConnectProblemPage /> },
  { path: '/connect/:linkToken', render: ({ linkToken }) => <ConnectPage linkToken={linkToken} /> },
  {
    path: '/data-deletion/:confirmationCode',
    render: ({ confirmationCode }) => <DataDeletionStatusPage confirmationCode={confirmationCode} />,
  },
]

// A public page when the path is one; every other path is the signed-in app, which goes to /login when the session
// ends.
export default function App() {
  const found = matchRoute(PUBLIC_PAGES, useLocation())
  return found ? found.route.render(found.params) : <SignedInApp />
}

function SignedInApp() {
  const [currentUser, setCurrentUser] = useState<CurrentUser | null>(null)

  const { error, setError } = useLoad(() => getJson<Account>('/api/me').then(
    (body) => {
      if (body) setCurrentUser({ username: body.username, can: (permission) => body.permissions.includes(permission) })
    },
    () => { throw new Error(ACCOUNT_NOT_LOADED) },
  ), [])

  function signOutAndSaySo() {
    signOut()
      .then(() => navigate(SIGNED_OUT_PATH))
      .catch((failure) => setError(wordingOf(failure, SIGN_OUT_FAILED)))
  }

  return (
    <div className="shell">
      <header className="topbar">
        <span className="title">Social Media Harvester</span>
        {currentUser && (
          <span className="who">
            {currentUser.username}
            <button type="button" className="link" onClick={signOutAndSaySo}>Sign out</button>
          </span>
        )}
        {error && <span role="alert" className="error">{error}</span>}
      </header>
      {currentUser && <Sidebar can={currentUser.can} />}
      <main className="content">{currentUser && <Page can={currentUser.can} />}</main>
    </div>
  )
}

function Page({ can }: { can: Can }) {
  const found = matchRoute(PAGES, useLocation())
  if (!found || found.route.ids?.some((name) => !isId(found.params[name]))) {
    return <h1>Page not found</h1>
  }
  if (!can(found.route.permission)) {
    return (
      <>
        <h1>{NOT_AVAILABLE_TO_ROLE}</h1>
        <p><Link to={START_PATH}>Back to the start page</Link></p>
      </>
    )
  }
  return found.route.render({ can, params: found.params })
}
