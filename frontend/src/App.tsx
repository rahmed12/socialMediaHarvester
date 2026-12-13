import { useEffect, useState, type Child } from './ui/index.ts'
import { Link, matchRoute, navigate, useLocation, type Params } from './ui/router.tsx'
import { getJson, signOut, wordingOf } from './api.ts'
import { isId } from './paths.ts'
import SignInPage from './SignInPage.tsx'
import ConnectPage from './ConnectPage.tsx'
import ConnectAccountsPage from './ConnectAccountsPage.tsx'
import ConnectDonePage from './ConnectDonePage.tsx'
import ConnectProblemPage from './ConnectProblemPage.tsx'
import DataDeletionStatusPage from './DataDeletionStatusPage.tsx'
import Sidebar, { startPath } from './Sidebar.tsx'
import UsersPage from './UsersPage.tsx'
import BrandsPage from './BrandsPage.tsx'
import BrandPage from './BrandPage.tsx'
import HandlesPage from './HandlesPage.tsx'
import HandlePage from './HandlePage.tsx'
import PostsPage from './PostsPage.tsx'
import RateLimitsPage from './RateLimitsPage.tsx'
import DeletionLogPage from './DeletionLogPage.tsx'
import AlertsPage from './AlertsPage.tsx'
import AuthorizationsPage from './AuthorizationsPage.tsx'
import CollectionRunsPage from './CollectionRunsPage.tsx'
import { canUse, type Role } from './roles.ts'

interface CurrentUser {
  email: string
  role: Role
}

interface PageRoute {
  path: string
  role: Role
  // The :params that are a Brand's or Handle's id; a page path with anything else there is not found.
  ids?: string[]
  render(context: { role: Role; params: Params }): Child
}

// The app's own pages, matched on the path, and the role each needs (any other path is not found); the server checks the same roles.
// Only Admins change Brands, Handles and Collection Schedules and see Raw Payloads; Operators and Admins start
// Manual Runs and restart Stopped Handles.
const PAGES: PageRoute[] = [
  { path: '/', role: 'VIEWER', render: ({ role }) => <StartPage role={role} /> },
  { path: '/users', role: 'ADMIN', render: () => <UsersPage /> },
  { path: '/brands', role: 'VIEWER', render: ({ role }) => <BrandsPage canChange={role === 'ADMIN'} /> },
  {
    path: '/brands/:brandId',
    role: 'VIEWER',
    ids: ['brandId'],
    render: ({ role, params }) => (
      <BrandPage brandId={params.brandId} canChange={role === 'ADMIN'} canRestart={canUse(role, 'OPERATOR')} />
    ),
  },
  {
    path: '/handles',
    role: 'VIEWER',
    render: ({ role }) => <HandlesPage canChange={role === 'ADMIN'} canRestart={canUse(role, 'OPERATOR')} />,
  },
  {
    path: '/handles/:handleId',
    role: 'VIEWER',
    ids: ['handleId'],
    render: ({ role, params }) => (
      <HandlePage
        handleId={params.handleId}
        canStartRuns={canUse(role, 'OPERATOR')}
        canSeeRawPayloads={role === 'ADMIN'}
        canChangeSchedule={role === 'ADMIN'}
      />
    ),
  },
  { path: '/posts', role: 'VIEWER', render: ({ role }) => <PostsPage canSeeRawPayloads={role === 'ADMIN'} /> },
  { path: '/rate-limits', role: 'OPERATOR', render: () => <RateLimitsPage /> },
  { path: '/alerts', role: 'OPERATOR', render: () => <AlertsPage /> },
  { path: '/collection-runs', role: 'OPERATOR', render: () => <CollectionRunsPage /> },
  { path: '/deletion-log', role: 'ADMIN', render: () => <DeletionLogPage /> },
  { path: '/authorizations', role: 'ADMIN', render: () => <AuthorizationsPage /> },
]

interface PublicRoute {
  path: string
  render(params: Params): Child
}

// The pages for people who are not signed in: the sign-in page, the Connect pages an account owner opens through a
// Connect Link (the fixed pages the server sends them back to from the Platform come before the link's own), and a
// Meta Data Deletion Request's status page.
const PUBLIC_PAGES: PublicRoute[] = [
  { path: '/login', render: () => <SignInPage /> },
  { path: '/connect/accounts', render: () => <ConnectAccountsPage /> },
  { path: '/connect/done', render: () => <ConnectDonePage /> },
  { path: '/connect/problem', render: () => <ConnectProblemPage /> },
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
  const [failed, setFailed] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    getJson('/api/me')
      .then((body: CurrentUser | null) => { if (!cancelled && body) setCurrentUser(body) })
      .catch(() => { if (!cancelled) setFailed('Could not load your account. Try reloading the page.') })
    return () => { cancelled = true }
  }, [])

  function signOutAndSaySo() {
    signOut()
      .then(() => navigate('/login?logout'))
      .catch((failure) => setFailed(wordingOf(failure, 'Could not sign out. Try again.')))
  }

  return (
    <div className="shell">
      <header className="topbar">
        <span className="title">Social Media Harvester</span>
        {currentUser && (
          <span className="who">
            {currentUser.email}
            <button type="button" className="link" onClick={signOutAndSaySo}>Sign out</button>
          </span>
        )}
        {failed && <span role="alert" className="error">{failed}</span>}
      </header>
      {currentUser && <Sidebar role={currentUser.role} />}
      <main className="content">{currentUser && <Page role={currentUser.role} />}</main>
    </div>
  )
}

function Page({ role }: { role: Role }) {
  const found = matchRoute(PAGES, useLocation())
  if (!found || found.route.ids?.some((name) => !isId(found.params[name]))) {
    return <h1>Page not found</h1>
  }
  if (!canUse(role, found.route.role)) {
    return (
      <>
        <h1>Not available to your role</h1>
        <p><Link to="/">Back to the start page</Link></p>
      </>
    )
  }
  return found.route.render({ role, params: found.params })
}

// The start page (/) shows the first screen the role's sidebar lists, under its own path.
function StartPage({ role }: { role: Role }) {
  useEffect(() => navigate(startPath(role), { replace: true }), [role])
  return null
}
