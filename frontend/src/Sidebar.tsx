import { getJson } from './api.ts'
import { ALERTS_PATH } from './paths.ts'
import { SIDEBAR_GROUPS, sidebarPages, type Can } from './pages.tsx'
import { useEffect, useState } from './ui/index.ts'
import { Link, useLocation } from './ui/router.tsx'

// Shows only the groups and items the signed-in user has the permission for, marks the page being shown (a Brand's or
// Handle's own page counts as its list), following in-page navigation, and, for those who work Alerts, how many are
// open.
export default function Sidebar({ can }: { can: Can }) {
  const currentPath = useLocation()
  const openAlerts = useOpenAlerts(can, currentPath)
  const pages = sidebarPages(can)
  const groups = SIDEBAR_GROUPS.filter((group) => pages.some((page) => page.sidebar.group === group))
  return (
    <nav aria-label="Sidebar" className="sidebar">
      {groups.map((group) => {
        const headingId = `sidebar-${group.toLowerCase()}`
        return (
          <section key={group} aria-labelledby={headingId}>
            <h2 id={headingId}>{group}</h2>
            <ul>
              {pages
                .filter((page) => page.sidebar.group === group)
                .map(({ path, sidebar: { title } }) => {
                  const countsOpenAlerts = path === ALERTS_PATH && openAlerts > 0
                  return (
                    <li key={title}>
                      <Link
                        to={path}
                        aria-current={isCurrent(path, currentPath) ? 'page' : undefined}
                        aria-label={countsOpenAlerts ? `Alerts, ${openAlerts} open` : undefined}
                      >
                        {title}
                        {countsOpenAlerts && <span className="chip bad">{openAlerts}</span>}
                      </Link>
                    </li>
                  )
                })}
            </ul>
          </section>
        )
      })}
    </nav>
  )
}

function isCurrent(href: string, currentPath: string) {
  return currentPath === href || currentPath.startsWith(`${href}/`)
}

// Read again on each page change, so acknowledging an Alert shows in the count once the user moves on.
function useOpenAlerts(can: Can, currentPath: string) {
  const [openAlerts, setOpenAlerts] = useState(0)
  useEffect(() => {
    if (!can('WORK_ALERTS')) return undefined
    let cancelled = false
    getJson('/api/alerts')
      .then((alerts: { state: string }[] | null) => {
        if (!cancelled && alerts) setOpenAlerts(alerts.filter((alert) => alert.state === 'OPEN').length)
      })
      // The count is a hint; the Alerts screen itself shows when Alerts cannot be loaded.
      .catch(() => {})
    return () => { cancelled = true }
  }, [can, currentPath])
  return openAlerts
}
