import { useEffect, type Child } from './ui/index.ts'
import { navigate, type Params } from './ui/router.tsx'
import { ALERTS_PATH, BRANDS_PATH, HANDLES_PATH, START_PATH } from './paths.ts'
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

// The sidebar's groups, in the order it shows them.
export const SIDEBAR_GROUPS = ['Data', 'Operate', 'Admin'] as const

export type SidebarGroup = (typeof SIDEBAR_GROUPS)[number]

export interface PageRoute {
  path: string
  role: Role
  // Listed in the sidebar under `group` as `title`; pages without it are reached through links.
  sidebar?: { group: SidebarGroup; title: string }
  // The :params that are a Brand's or Handle's id; a page path with anything else there is not found.
  ids?: string[]
  render(context: { role: Role; params: Params }): Child
}

// The signed-in app's pages, in sidebar order, and the lowest role each needs (any other path is not found); the
// server checks the same roles. Only Admins change Brands, Handles and Collection Schedules and see Raw Payloads;
// Operators and Admins start Manual Runs and restart Stopped Handles.
export const PAGES: PageRoute[] = [
  { path: START_PATH, role: 'VIEWER', render: ({ role }) => <StartPage role={role} /> },
  {
    path: BRANDS_PATH,
    role: 'VIEWER',
    sidebar: { group: 'Data', title: 'Brands' },
    render: ({ role }) => <BrandsPage canChange={canUse(role, 'ADMIN')} />,
  },
  {
    path: `${BRANDS_PATH}/:brandId`,
    role: 'VIEWER',
    ids: ['brandId'],
    render: ({ role, params }) => (
      <BrandPage brandId={params.brandId} canChange={canUse(role, 'ADMIN')} canRestart={canUse(role, 'OPERATOR')} />
    ),
  },
  {
    path: HANDLES_PATH,
    role: 'VIEWER',
    sidebar: { group: 'Data', title: 'Handles' },
    render: ({ role }) => <HandlesPage canChange={canUse(role, 'ADMIN')} canRestart={canUse(role, 'OPERATOR')} />,
  },
  {
    path: `${HANDLES_PATH}/:handleId`,
    role: 'VIEWER',
    ids: ['handleId'],
    render: ({ role, params }) => (
      <HandlePage
        handleId={params.handleId}
        canStartRuns={canUse(role, 'OPERATOR')}
        canSeeRawPayloads={canUse(role, 'ADMIN')}
        canChangeSchedule={canUse(role, 'ADMIN')}
      />
    ),
  },
  {
    path: '/posts',
    role: 'VIEWER',
    sidebar: { group: 'Data', title: 'Posts' },
    render: ({ role }) => <PostsPage canSeeRawPayloads={canUse(role, 'ADMIN')} />,
  },
  { path: ALERTS_PATH, role: 'OPERATOR', sidebar: { group: 'Operate', title: 'Alerts' }, render: () => <AlertsPage /> },
  {
    path: '/collection-runs',
    role: 'OPERATOR',
    sidebar: { group: 'Operate', title: 'Collection Runs' },
    render: () => <CollectionRunsPage />,
  },
  {
    path: '/rate-limits',
    role: 'OPERATOR',
    sidebar: { group: 'Operate', title: 'Rate Limits' },
    render: () => <RateLimitsPage />,
  },
  { path: '/users', role: 'ADMIN', sidebar: { group: 'Admin', title: 'Users' }, render: () => <UsersPage /> },
  {
    path: '/deletion-log',
    role: 'ADMIN',
    sidebar: { group: 'Admin', title: 'Deletion Log & purge' },
    render: () => <DeletionLogPage />,
  },
  {
    path: '/authorizations',
    role: 'ADMIN',
    sidebar: { group: 'Admin', title: 'Authorizations & Connect Links' },
    render: () => <AuthorizationsPage />,
  },
]

export type SidebarPage = PageRoute & Required<Pick<PageRoute, 'sidebar'>>

// The pages the role's sidebar lists, in order.
export function sidebarPages(role: Role): SidebarPage[] {
  return PAGES.filter((page): page is SidebarPage => page.sidebar !== undefined && canUse(role, page.role))
}

// The start page of the role: the first page its sidebar lists.
export function startPath(role: Role): string {
  return sidebarPages(role)[0].path
}

// The start page (/) shows the first screen the role's sidebar lists, under its own path.
function StartPage({ role }: { role: Role }) {
  useEffect(() => navigate(startPath(role), { replace: true }), [role])
  return null
}
