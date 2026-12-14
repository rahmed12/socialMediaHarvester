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
import type { Permission } from './permissions.ts'

// The sidebar's groups, in the order it shows them.
export const SIDEBAR_GROUPS = ['Data', 'Operate', 'Admin'] as const

export type SidebarGroup = (typeof SIDEBAR_GROUPS)[number]

// Whether the signed-in user has a permission.
export type Can = (permission: Permission) => boolean

export interface PageRoute {
  path: string
  permission: Permission
  // Listed in the sidebar under `group` as `title`; pages without it are reached through links.
  sidebar?: { group: SidebarGroup; title: string }
  // The :params that are a Brand's or Handle's id; a page path with anything else there is not found.
  ids?: string[]
  render(context: { can: Can; params: Params }): Child
}

// The signed-in app's pages, in sidebar order, and the permission each needs (any other path is not found). /api/me
// says which permissions the user has; the server checks them again on every request.
export const PAGES: PageRoute[] = [
  { path: START_PATH, permission: 'READ_DATA', render: ({ can }) => <StartPage can={can} /> },
  {
    path: BRANDS_PATH,
    permission: 'READ_DATA',
    sidebar: { group: 'Data', title: 'Brands' },
    render: ({ can }) => <BrandsPage canChange={can('MANAGE_BRANDS_AND_HANDLES')} />,
  },
  {
    path: `${BRANDS_PATH}/:brandId`,
    permission: 'READ_DATA',
    ids: ['brandId'],
    render: ({ can, params }) => (
      <BrandPage
        brandId={params.brandId}
        canChange={can('MANAGE_BRANDS_AND_HANDLES')}
        canRestart={can('START_RUNS')}
        canSendConnectLinks={can('MANAGE_AUTHORIZATIONS')}
      />
    ),
  },
  {
    path: HANDLES_PATH,
    permission: 'READ_DATA',
    sidebar: { group: 'Data', title: 'Handles' },
    render: ({ can }) => <HandlesPage canChange={can('MANAGE_BRANDS_AND_HANDLES')} canRestart={can('START_RUNS')} />,
  },
  {
    path: `${HANDLES_PATH}/:handleId`,
    permission: 'READ_DATA',
    ids: ['handleId'],
    render: ({ can, params }) => (
      <HandlePage
        handleId={params.handleId}
        canStartRuns={can('START_RUNS')}
        canSeeRawPayloads={can('SEE_RAW_PAYLOADS')}
        canChangeSchedule={can('MANAGE_BRANDS_AND_HANDLES')}
      />
    ),
  },
  {
    path: '/posts',
    permission: 'READ_DATA',
    sidebar: { group: 'Data', title: 'Posts' },
    render: ({ can }) => <PostsPage canSeeRawPayloads={can('SEE_RAW_PAYLOADS')} />,
  },
  {
    path: ALERTS_PATH,
    permission: 'WORK_ALERTS',
    sidebar: { group: 'Operate', title: 'Alerts' },
    render: () => <AlertsPage />,
  },
  {
    path: '/collection-runs',
    permission: 'SEE_COLLECTION_RUNS',
    sidebar: { group: 'Operate', title: 'Collection Runs' },
    render: () => <CollectionRunsPage />,
  },
  {
    path: '/rate-limits',
    permission: 'SEE_RATE_LIMITS',
    sidebar: { group: 'Operate', title: 'Rate Limits' },
    render: () => <RateLimitsPage />,
  },
  {
    path: '/users',
    permission: 'MANAGE_USERS',
    sidebar: { group: 'Admin', title: 'Users' },
    render: () => <UsersPage />,
  },
  {
    path: '/deletion-log',
    permission: 'MANAGE_PURGES',
    sidebar: { group: 'Admin', title: 'Deletion Log & purge' },
    render: () => <DeletionLogPage />,
  },
  {
    path: '/authorizations',
    permission: 'MANAGE_AUTHORIZATIONS',
    sidebar: { group: 'Admin', title: 'Authorizations & Connect Links' },
    render: () => <AuthorizationsPage />,
  },
]

export type SidebarPage = PageRoute & Required<Pick<PageRoute, 'sidebar'>>

// The pages the user's sidebar lists, in order.
export function sidebarPages(can: Can): SidebarPage[] {
  return PAGES.filter((page): page is SidebarPage => page.sidebar !== undefined && can(page.permission))
}

// The user's start page: the first page their sidebar lists.
export function startPath(can: Can): string {
  return sidebarPages(can)[0].path
}

// The start page (/) shows the first screen the user's sidebar lists, under its own path.
function StartPage({ can }: { can: Can }) {
  useEffect(() => navigate(startPath(can), { replace: true }), [can])
  return null
}
