import { useEffect, useState, type Child } from './ui/index.ts'
import Sidebar from './Sidebar.tsx'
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
  path: RegExp
  role: Role
  render(context: { role: Role; match: RegExpMatchArray }): Child
}

// The app's own pages, matched on the path, and the role each needs; the server checks the same roles.
// Only Admins change Brands, Handles and Collection Schedules and see Raw Payloads; Operators and Admins start
// Manual Runs and restart Stopped Handles.
const PAGES: PageRoute[] = [
  { path: /^\/users$/, role: 'ADMIN', render: () => <UsersPage /> },
  { path: /^\/brands$/, role: 'VIEWER', render: ({ role }) => <BrandsPage canChange={role === 'ADMIN'} /> },
  {
    path: /^\/brands\/(\d+)$/,
    role: 'VIEWER',
    render: ({ role, match }) => (
      <BrandPage brandId={match[1]} canChange={role === 'ADMIN'} canRestart={canUse(role, 'OPERATOR')} />
    ),
  },
  {
    path: /^\/handles$/,
    role: 'VIEWER',
    render: ({ role }) => <HandlesPage canChange={role === 'ADMIN'} canRestart={canUse(role, 'OPERATOR')} />,
  },
  {
    path: /^\/handles\/(\d+)$/,
    role: 'VIEWER',
    render: ({ role, match }) => (
      <HandlePage
        handleId={match[1]}
        canStartRuns={canUse(role, 'OPERATOR')}
        canSeeRawPayloads={role === 'ADMIN'}
        canChangeSchedule={role === 'ADMIN'}
      />
    ),
  },
  { path: /^\/posts$/, role: 'VIEWER', render: ({ role }) => <PostsPage canSeeRawPayloads={role === 'ADMIN'} /> },
  { path: /^\/rate-limits$/, role: 'OPERATOR', render: () => <RateLimitsPage /> },
  { path: /^\/alerts$/, role: 'OPERATOR', render: () => <AlertsPage /> },
  { path: /^\/collection-runs$/, role: 'OPERATOR', render: () => <CollectionRunsPage /> },
  { path: /^\/deletion-log$/, role: 'ADMIN', render: () => <DeletionLogPage /> },
  { path: /^\/authorizations$/, role: 'ADMIN', render: () => <AuthorizationsPage /> },
]

export default function App() {
  const [currentUser, setCurrentUser] = useState<CurrentUser | null>(null)
  const [failed, setFailed] = useState(false)

  useEffect(() => {
    let cancelled = false
    fetch('/api/me', { headers: { Accept: 'application/json' } })
      .then((response) => {
        if (response.status === 401) {
          window.location.assign('/login')
          return null
        }
        if (!response.ok) {
          throw new Error(`/api/me answered ${response.status}`)
        }
        return response.json()
      })
      .then((body: CurrentUser | null) => { if (!cancelled && body) setCurrentUser(body) })
      .catch(() => { if (!cancelled) setFailed(true) })
    return () => { cancelled = true }
  }, [])

  return (
    <div className="shell">
      <header className="topbar">
        <span className="title">Social Media Harvester</span>
        {currentUser && <span className="who">{currentUser.email}</span>}
        {failed && <span role="alert" className="error">Could not load your account. Try reloading the page.</span>}
      </header>
      {currentUser && <Sidebar role={currentUser.role} currentPath={window.location.pathname} />}
      <main className="content">{currentUser && <Page role={currentUser.role} />}</main>
    </div>
  )
}

function Page({ role }: { role: Role }) {
  const pathname = window.location.pathname
  const page = PAGES.find((candidate) => candidate.path.test(pathname))
  if (!page) {
    return null
  }
  if (!canUse(role, page.role)) {
    return <h1>Not available to your role</h1>
  }
  const match = pathname.match(page.path)
  return match && page.render({ role, match })
}
