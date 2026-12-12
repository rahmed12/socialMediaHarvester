import { getJson } from './api.ts'
import { canUse, type Role } from './roles.ts'
import { useEffect, useState } from './ui/index.ts'
import { Link, useLocation } from './ui/router.tsx'

interface SidebarGroup {
  name: string
  role: Role
  items: { label: string; href: string; role: Role }[]
}

// The sidebar groups and the role each item needs. Later tickets add items.
const GROUPS: SidebarGroup[] = [
  {
    name: 'Data',
    role: 'VIEWER',
    items: [
      { label: 'Brands', href: '/brands', role: 'VIEWER' },
      { label: 'Handles', href: '/handles', role: 'VIEWER' },
      { label: 'Posts', href: '/posts', role: 'VIEWER' },
    ],
  },
  {
    name: 'Operate',
    role: 'OPERATOR',
    items: [
      { label: 'Alerts', href: '/alerts', role: 'OPERATOR' },
      { label: 'Collection Runs', href: '/collection-runs', role: 'OPERATOR' },
      { label: 'Rate Limits', href: '/rate-limits', role: 'OPERATOR' },
    ],
  },
  {
    name: 'Admin',
    role: 'ADMIN',
    items: [
      { label: 'Users', href: '/users', role: 'ADMIN' },
      { label: 'Deletion Log & purge', href: '/deletion-log', role: 'ADMIN' },
      { label: 'Authorizations & Connect Links', href: '/authorizations', role: 'ADMIN' },
    ],
  },
]

// Shows only the groups and items the signed-in role can use, marks the page being shown (a Brand's or Handle's own
// page counts as its list), following in-page navigation, and, for Operators and Admins, how many Alerts are open.
export default function Sidebar({ role }: { role: Role }) {
  const currentPath = useLocation()
  const openAlerts = useOpenAlerts(role, currentPath)
  const groups = GROUPS.filter((group) => canUse(role, group.role))
  return (
    <nav aria-label="Sidebar" className="sidebar">
      {groups.map((group) => {
        const headingId = `sidebar-${group.name.toLowerCase()}`
        return (
          <section key={group.name} aria-labelledby={headingId}>
            <h2 id={headingId}>{group.name}</h2>
            <ul>
              {group.items
                .filter((item) => canUse(role, item.role))
                .map((item) => (
                  <li key={item.label}>
                    <Link
                      to={item.href}
                      aria-current={isCurrent(item.href, currentPath) ? 'page' : undefined}
                      aria-label={item.href === '/alerts' && openAlerts > 0 ? `Alerts, ${openAlerts} open` : undefined}
                    >
                      {item.label}
                      {item.href === '/alerts' && openAlerts > 0 && <span className="chip bad">{openAlerts}</span>}
                    </Link>
                  </li>
                ))}
            </ul>
          </section>
        )
      })}
    </nav>
  )
}

// The start page of the role: the first item its sidebar shows.
export function startPath(role: Role): string {
  const items = GROUPS.flatMap((group) => (canUse(role, group.role) ? group.items : []))
  return items.find((item) => canUse(role, item.role))!.href
}

function isCurrent(href: string, currentPath: string) {
  return currentPath === href || currentPath.startsWith(`${href}/`)
}

// Read again on each page change, so acknowledging an Alert shows in the count once the user moves on.
function useOpenAlerts(role: Role, currentPath: string) {
  const [openAlerts, setOpenAlerts] = useState(0)
  useEffect(() => {
    if (!canUse(role, 'OPERATOR')) return undefined
    let cancelled = false
    getJson('/api/alerts')
      .then((alerts: { state: string }[] | null) => {
        if (!cancelled && alerts) setOpenAlerts(alerts.filter((alert) => alert.state === 'OPEN').length)
      })
      // The count is a hint; the Alerts screen itself shows when Alerts cannot be loaded.
      .catch(() => {})
    return () => { cancelled = true }
  }, [role, currentPath])
  return openAlerts
}
