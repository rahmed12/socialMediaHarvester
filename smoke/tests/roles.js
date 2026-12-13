// What each role may open and do, as the smoke tests check it. A ticket that adds a screen or an action adds a row
// here; the specs check every row for every role. Roles include the ones before them (GLOSSARY.md).
export const ROLES = ['VIEWER', 'OPERATOR', 'ADMIN']

export function canUse(role, requiredRole) {
  return ROLES.indexOf(role) >= ROLES.indexOf(requiredRole)
}

// The app's screens: the path opened, the heading it shows, the lowest role allowed, and its sidebar label (if any).
// `path` may use the seeded data (see seed.js).
export const PAGES = [
  { path: () => '/brands', heading: 'Brands', role: 'VIEWER', sidebar: 'Brands' },
  { path: () => '/handles', heading: 'Handles', role: 'VIEWER', sidebar: 'Handles' },
  { path: () => '/posts', heading: 'Posts', role: 'VIEWER', sidebar: 'Posts' },
  { path: (seed) => `/brands/${seed.brand.id}`, heading: (seed) => seed.brand.name, role: 'VIEWER' },
  { path: (seed) => `/handles/${seed.handle.id}`, heading: (seed) => seed.handle.name, role: 'VIEWER' },
  { path: () => '/collection-runs', heading: 'Collection Runs', role: 'OPERATOR', sidebar: 'Collection Runs' },
  { path: () => '/rate-limits', heading: 'Rate Limits', role: 'OPERATOR', sidebar: 'Rate Limits' },
  { path: () => '/alerts', heading: 'Alerts', role: 'OPERATOR', sidebar: 'Alerts' },
  { path: () => '/users', heading: 'Users', role: 'ADMIN', sidebar: 'Users' },
  { path: () => '/deletion-log', heading: 'Deletion Log & purge', role: 'ADMIN', sidebar: 'Deletion Log & purge' },
  { path: () => '/authorizations', heading: 'Authorizations & Connect Links', role: 'ADMIN', sidebar: 'Authorizations & Connect Links' },
  // Pages open to anyone, signed in or not: the sign-in page, and the pages for account owners and Meta
  // (connect.spec.js opens those signed out). Without a Platform Login under way the Connect pages say nothing was
  // connected.
  { path: () => '/login', heading: 'Sign in', role: 'VIEWER' },
  { path: () => '/connect/no-such-link', heading: 'Nothing was connected', role: 'VIEWER' },
  { path: () => '/connect/accounts', heading: 'Nothing was connected', role: 'VIEWER' },
  { path: () => '/connect/done', heading: 'Nothing was connected', role: 'VIEWER' },
  { path: () => '/connect/problem', heading: 'Nothing was connected', role: 'VIEWER' },
  { path: () => '/data-deletion/no-such-code', heading: 'Data deletion request', role: 'VIEWER' },
]

// Controls only some roles get: the page they are on, the control's accessible role and name, and the lowest role
// that sees it. A control inside a tab names the `tab` to open and a `ready` text the tab shows once its data loaded.
export const ACTIONS = [
  { page: () => '/brands', control: 'button', name: () => 'Add Brand', role: 'ADMIN' },
  { page: (seed) => `/brands/${seed.brand.id}`, control: 'button', name: () => 'Remove Brand and its Handles', role: 'ADMIN' },
  { page: (seed) => `/brands/${seed.brand.id}`, control: 'tab', name: () => 'Connect Links', role: 'ADMIN' },
  { page: (seed) => `/brands/${seed.brand.id}`, control: 'button', name: () => 'Start Manual Run for this Brand', role: 'OPERATOR' },
  { page: () => '/handles', control: 'button', name: (seed) => `Remove ${seed.handle.name}`, role: 'ADMIN' },
  { page: () => '/handles', control: 'button', name: (seed) => `Run ${seed.handle.name}`, role: 'OPERATOR' },
  { page: () => '/handles', control: 'button', name: () => 'Start Manual Run for a whole Platform', role: 'OPERATOR' },
  { page: (seed) => `/handles/${seed.handle.id}`, control: 'button', name: () => 'Start Manual Run', role: 'OPERATOR' },
  {
    page: (seed) => `/handles/${seed.handle.id}`, tab: 'Schedule', ready: 'Next run',
    control: 'button', name: () => 'Save schedule', role: 'ADMIN',
  },
  {
    page: (seed) => `/handles/${seed.handle.id}`, tab: 'Schedule', ready: 'Next run',
    control: 'button', name: () => 'Save Tracking Window', role: 'ADMIN',
  },
]
