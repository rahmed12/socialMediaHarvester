import { useEffect, useState } from 'react'
import Sidebar from './Sidebar.jsx'
import UsersPage from './UsersPage.jsx'
import BrandsPage from './BrandsPage.jsx'
import BrandPage from './BrandPage.jsx'
import HandlesPage from './HandlesPage.jsx'
import HandlePage from './HandlePage.jsx'
import PostsPage from './PostsPage.jsx'
import RateLimitsPage from './RateLimitsPage.jsx'
import DeletionLogPage from './DeletionLogPage.jsx'
import AlertsPage from './AlertsPage.jsx'
import AuthorizationsPage from './AuthorizationsPage.jsx'
import CollectionRunsPage from './CollectionRunsPage.jsx'
import { canUse } from './roles.js'

// The React app's own pages, matched on the path, and the role each needs; the server checks the same roles.
// Only Admins change Brands, Handles and Collection Schedules and see Raw Payloads; Operators and Admins start
// Manual Runs and restart Stopped Handles.
const PAGES = [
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
  const [currentUser, setCurrentUser] = useState(null)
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
      .then((body) => { if (!cancelled && body) setCurrentUser(body) })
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
      {currentUser && <Sidebar role={currentUser.role} />}
      <main className="content">{currentUser && <Page role={currentUser.role} />}</main>
    </div>
  )
}

function Page({ role }) {
  const pathname = window.location.pathname
  const page = PAGES.find((candidate) => candidate.path.test(pathname))
  if (!page) {
    return null
  }
  if (!canUse(role, page.role)) {
    return <h1>Not available to your role</h1>
  }
  return page.render({ role, match: pathname.match(page.path) })
}
