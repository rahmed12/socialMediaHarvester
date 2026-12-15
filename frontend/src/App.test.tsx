import { fireEvent, present, render, screen, within } from './ui/testing.ts'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import App, { ACCOUNT_NOT_LOADED, NOT_AVAILABLE_TO_ROLE, SIGN_OUT_FAILED } from './App.tsx'
import { forgetCsrfToken } from './api.ts'
import type { Role } from './roles.ts'
import type { Permission } from './permissions.ts'

// What /api/me answers for each role.
const OPERATOR_PERMISSIONS: Permission[] =
  ['READ_DATA', 'WORK_ALERTS', 'SEE_RATE_LIMITS', 'SEE_COLLECTION_RUNS', 'START_RUNS']
const PERMISSIONS: Record<Role, Permission[]> = {
  VIEWER: ['READ_DATA'],
  OPERATOR: OPERATOR_PERMISSIONS,
  ADMIN: [...OPERATOR_PERMISSIONS, 'MANAGE_BRANDS_AND_HANDLES', 'MANAGE_AUTHORIZATIONS', 'MANAGE_PURGES',
    'MANAGE_USERS', 'SEE_RAW_PAYLOADS', 'USE_ACTUATOR'],
}

function answerCurrentUserWith(response: () => Response) {
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/me') return response()
    if (url === '/api/csrf') return json({ headerName: 'X-XSRF-TOKEN', token: 'token-1' })
    if (url === '/login' || url === '/logout') return new Response(null, { status: 204 })
    return json([])
  }))
}

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
}

function signedInAs(role: Role, pathname = '/') {
  answerCurrentUserWith(() => json({ username: `${role.toLowerCase()}.one`, role, permissions: PERMISSIONS[role] }))
  window.history.replaceState(null, '', pathname)
}

beforeEach(() => {
  forgetCsrfToken()
  signedInAs('ADMIN')
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('an Admin sees the Data, Operate and Admin groups, with Users under Admin', async () => {
  render(<App />)

  const sidebar = await screen.findByRole('navigation', { name: 'Sidebar' })
  for (const group of ['Data', 'Operate', 'Admin']) {
    expect(within(sidebar).getByRole('region', { name: group })).toBeInTheDocument()
  }
  const admin = within(sidebar).getByRole('region', { name: 'Admin' })
  expect(within(admin).getByRole('link', { name: 'Users' })).toHaveAttribute('href', '/users')
  expect(within(admin).getByRole('link', { name: 'Deletion Log & purge' })).toHaveAttribute('href', '/deletion-log')
})

test('a Viewer sees only what a Viewer can use', async () => {
  signedInAs('VIEWER')

  render(<App />)

  const sidebar = await screen.findByRole('navigation', { name: 'Sidebar' })
  const data = within(sidebar).getByRole('region', { name: 'Data' })
  expect(within(data).getByRole('link', { name: 'Brands' })).toHaveAttribute('href', '/brands')
  expect(within(data).getByRole('link', { name: 'Handles' })).toHaveAttribute('href', '/handles')
  expect(within(data).getByRole('link', { name: 'Posts' })).toHaveAttribute('href', '/posts')
  expect(within(sidebar).queryByRole('region', { name: 'Operate' })).not.toBeInTheDocument()
  expect(within(sidebar).queryByRole('region', { name: 'Admin' })).not.toBeInTheDocument()
  expect(within(sidebar).queryByRole('link', { name: 'Users' })).not.toBeInTheDocument()
})

test('an Operator sees the Operate group but not the Admin one', async () => {
  signedInAs('OPERATOR')

  render(<App />)

  const sidebar = await screen.findByRole('navigation', { name: 'Sidebar' })
  const operate = within(sidebar).getByRole('region', { name: 'Operate' })
  expect(within(operate).getByRole('link', { name: 'Rate Limits' })).toHaveAttribute('href', '/rate-limits')
  expect(within(operate).getByRole('link', { name: 'Alerts' })).toHaveAttribute('href', '/alerts')
  expect(within(operate).getByRole('link', { name: 'Collection Runs' }))
    .toHaveAttribute('href', '/collection-runs')
  expect(within(sidebar).queryByRole('region', { name: 'Admin' })).not.toBeInTheDocument()
})

test('a Viewer opening /rate-limits is told it is not available to their role', async () => {
  signedInAs('VIEWER', '/rate-limits')

  render(<App />)

  expect(await screen.findByRole('heading', { name: NOT_AVAILABLE_TO_ROLE })).toBeInTheDocument()
})

test('a Viewer opening /alerts is told it is not available to their role', async () => {
  signedInAs('VIEWER', '/alerts')

  render(<App />)

  expect(await screen.findByRole('heading', { name: NOT_AVAILABLE_TO_ROLE })).toBeInTheDocument()
})

test('a direct link to a page the role cannot open says so', async () => {
  signedInAs('OPERATOR', '/users')

  render(<App />)

  expect(await screen.findByRole('heading', { name: NOT_AVAILABLE_TO_ROLE })).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Back to the start page' })).toHaveAttribute('href', '/')
  expect(fetch).not.toHaveBeenCalledWith('/api/users', expect.anything())
})

test('an Operator opening /deletion-log is told it is not available to their role', async () => {
  signedInAs('OPERATOR', '/deletion-log')

  render(<App />)

  expect(await screen.findByRole('heading', { name: NOT_AVAILABLE_TO_ROLE })).toBeInTheDocument()
  expect(fetch).not.toHaveBeenCalledWith('/api/deletion-log', expect.anything())
})

test('an Admin opening /users sees the Users screen', async () => {
  signedInAs('ADMIN', '/users')

  render(<App />)

  expect(await screen.findByRole('heading', { name: 'Users' })).toBeInTheDocument()
})

test('an unknown page shows the not found screen', async () => {
  signedInAs('ADMIN', '/no-such-page')

  render(<App />)

  expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
  expect(screen.getByRole('navigation', { name: 'Sidebar' })).toBeInTheDocument()
})

test('a sidebar link shows its screen without loading a page', async () => {
  signedInAs('ADMIN', '/no-such-page')
  render(<App />)
  const sidebar = await screen.findByRole('navigation', { name: 'Sidebar' })

  fireEvent.click(within(sidebar).getByRole('link', { name: 'Users' }))

  expect(window.location.pathname).toBe('/users')
  expect(await screen.findByRole('heading', { name: 'Users' })).toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: 'Page not found' })).not.toBeInTheDocument()
})

test('the top bar shows the signed-in user\'s username', async () => {
  render(<App />)

  const banner = await screen.findByRole('banner')
  expect(await within(banner).findByText('admin.one')).toBeInTheDocument()
  expect(banner).not.toHaveTextContent('@')
  expect(fetch).toHaveBeenCalledWith('/api/me', expect.anything())
})

test('the top bar inserts the username as text', async () => {
  answerCurrentUserWith(() => json({ username: '<b>bold</b>', role: 'VIEWER', permissions: PERMISSIONS.VIEWER }))
  render(<App />)

  const banner = await screen.findByRole('banner')
  expect(await within(banner).findByText('<b>bold</b>')).toBeInTheDocument()
  expect(banner.querySelector('b')).toBeNull()
})

test('sends a signed-out user to the sign-in page', async () => {
  answerCurrentUserWith(() => new Response(null, { status: 401 }))
  window.history.replaceState(null, '', '/brands')

  render(<App />)

  expect(await screen.findByRole('heading', { level: 1, name: 'Sign in' })).toBeInTheDocument()
  expect(`${window.location.pathname}${window.location.search}`).toBe('/login?next=%2Fbrands')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.queryByRole('navigation', { name: 'Sidebar' })).not.toBeInTheDocument()
})

test('the sign-in page asks for no account', async () => {
  window.history.replaceState(null, '', '/login')

  render(<App />)

  expect(screen.getByRole('heading', { level: 1, name: 'Sign in' })).toBeInTheDocument()
  expect(fetch).not.toHaveBeenCalledWith('/api/me', expect.anything())
})

test.each([
  ['/data-deletion/Q2hhbmdlZA', 'Data deletion request'],
  ['/connect/link-token', 'Connect your accounts'],
  ['/connect/accounts', 'Choose accounts to connect'],
  ['/connect/problem', 'Nothing was connected'],
])('%s is open to anyone: it asks for no account', async (path, heading) => {
  vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify({ status: 404, detail: 'Not found' }),
    { status: 404, headers: { 'Content-Type': 'application/problem+json' } })))
  window.history.replaceState(null, '', path)

  render(<App />)

  expect(screen.getByRole('heading', { level: 1, name: heading })).toBeInTheDocument()
  expect(fetch).not.toHaveBeenCalledWith('/api/me', expect.anything())
  expect(window.location.pathname).toBe(path)
})

test('signing in opens the app as the signed-in user', async () => {
  window.history.replaceState(null, '', '/login')
  render(<App />)

  fireEvent.input(screen.getByLabelText('Email'), { target: { value: 'admin@harvester.test' } })
  fireEvent.input(screen.getByLabelText('Password'), { target: { value: 'the-password' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))

  expect(await screen.findByRole('navigation', { name: 'Sidebar' })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/brands')
  expect(screen.getByText('admin.one')).toBeInTheDocument()
})

test('signing in returns to the page that was asked for', async () => {
  window.history.replaceState(null, '', '/login?next=%2Fusers')
  render(<App />)

  signInAs('admin@harvester.test')

  expect(await screen.findByRole('heading', { name: 'Users' })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/users')
})

test.each([
  'https://evil.example/',
  '//evil.example/',
  '/\\evil.example/',
  'javascript:alert(1)',
])('signing in with ?next=%s goes to the start page, never another site', async (next) => {
  window.history.replaceState(null, '', `/login?${new URLSearchParams({ next })}`)
  render(<App />)

  signInAs('admin@harvester.test')

  expect(await screen.findByRole('heading', { level: 1, name: 'Brands' })).toBeInTheDocument()
  expect(window.location.href).toBe(`${window.location.origin}/brands`)
  expect(document.body).not.toHaveTextContent('evil.example')
})

test.each([
  ['VIEWER'],
  ['OPERATOR'],
  ['ADMIN'],
] as [Role][])('the start page opens the first screen in the sidebar of %s', async (role) => {
  signedInAs(role, '/')

  render(<App />)

  expect(await screen.findByRole('heading', { level: 1, name: 'Brands' })).toBeInTheDocument()
  expect(window.location.pathname).toBe('/brands')
  const sidebar = screen.getByRole('navigation', { name: 'Sidebar' })
  expect(within(sidebar).getByRole('link', { name: 'Brands' })).toHaveAttribute('aria-current', 'page')
})

test.each(['/brands/abc', '/handles/abc', '/brands/1x'])('%s is not found: a Brand or Handle id is a number',
  async (path) => {
    signedInAs('ADMIN', path)

    render(<App />)

    expect(await screen.findByRole('heading', { name: 'Page not found' })).toBeInTheDocument()
    expect(vi.mocked(fetch).mock.calls.map(([url]) => url)).not.toContainEqual(expect.stringContaining('abc'))
  })

function signInAs(email: string) {
  fireEvent.input(screen.getByLabelText('Email'), { target: { value: email } })
  fireEvent.input(screen.getByLabelText('Password'), { target: { value: 'the-password' } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

test('signing out shows the sign-in page saying so', async () => {
  render(<App />)

  fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))

  expect(await screen.findByRole('status')).toHaveTextContent('You have been signed out.')
  expect(screen.getByRole('heading', { level: 1, name: 'Sign in' })).toBeInTheDocument()
  expect(screen.queryByText('admin.one')).not.toBeInTheDocument()
  const [, request] = present(vi.mocked(fetch).mock.calls.find(([url]) => url === '/logout'))
  expect(request?.method).toBe('POST')
  expect(new Headers(request?.headers).get('X-XSRF-TOKEN')).toBe('token-1')
})

test('shows an error when the server answers with an error', async () => {
  answerCurrentUserWith(() => new Response(null, { status: 500 }))

  render(<App />)

  expect(await screen.findByRole('alert')).toHaveTextContent(ACCOUNT_NOT_LOADED)
  expect(window.location.pathname).toBe('/')
})

test('shows an error when the server cannot be reached', async () => {
  answerCurrentUserWith(() => { throw new TypeError('Failed to fetch') })

  render(<App />)

  expect(await screen.findByRole('alert')).toHaveTextContent(ACCOUNT_NOT_LOADED)
})

function answerSignOutWith(response: () => Response) {
  const answerTheRest = present(vi.mocked(fetch).getMockImplementation())
  vi.stubGlobal('fetch', vi.fn(async (url: string, init?: RequestInit) =>
    url === '/logout' ? response() : answerTheRest(url, init)))
}

test('a refused sign-out shows the server\'s problem in an alert and stays signed in', async () => {
  answerSignOutWith(() => new Response(
    JSON.stringify({ status: 403, title: 'Forbidden', detail: 'The server says sign-out failed.' }),
    { status: 403, headers: { 'Content-Type': 'application/problem+json' } }))
  render(<App />)

  fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('The server says sign-out failed.')
  expect(screen.getByText('admin.one')).toBeInTheDocument()
  expect(window.location.pathname).not.toBe('/login')
})

test('a sign-out failing without a problem body says it could not sign out', async () => {
  answerSignOutWith(() => new Response('Access Denied', { status: 403 }))
  render(<App />)

  fireEvent.click(await screen.findByRole('button', { name: 'Sign out' }))

  expect(await screen.findByRole('alert')).toHaveTextContent(SIGN_OUT_FAILED)
  expect(screen.queryByText('Access Denied')).not.toBeInTheDocument()
})
