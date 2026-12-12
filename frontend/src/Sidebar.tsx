import { canUse, type Role } from './roles.ts'
import { Link } from './ui/router.tsx'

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

// Shows only the groups and items the signed-in role can use.
export default function Sidebar({ role }: { role: Role }) {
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
                .map((item) => <li key={item.label}><Link to={item.href}>{item.label}</Link></li>)}
            </ul>
          </section>
        )
      })}
    </nav>
  )
}
