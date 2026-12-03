import { useEffect, useState } from 'react'
import Sidebar from './Sidebar.jsx'
import UsersPage from './UsersPage.jsx'
import { canUse } from './roles.js'

// The React app's own pages and the role each needs; the server checks the same roles.
const PAGES = {
  '/users': { role: 'ADMIN', render: () => <UsersPage /> },
}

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
  const page = PAGES[window.location.pathname]
  if (!page) {
    return null
  }
  if (!canUse(role, page.role)) {
    return <h1>Not available to your role</h1>
  }
  return page.render()
}
