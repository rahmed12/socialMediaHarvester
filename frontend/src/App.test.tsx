import { fireEvent, render, screen, waitFor, within } from './ui/testing.ts'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import App from './App.tsx'
import type { Role } from './roles.ts'

function answerCurrentUserWith(response: () => Response) {
  vi.stubGlobal('fetch', vi.fn(async (url: string) => (url === '/api/me' ? response() : json([]))))
}

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
}

function signedInAs(role: Role, pathname = '/') {
  answerCurrentUserWith(() => json({ email: `${role.toLowerCase()}@harvester.test`, role }))
  vi.stubGlobal('location', { assign: vi.fn(), pathname })
}

beforeEach(() => {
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

  expect(await screen.findByRole('heading', { name: 'Not available to your role' })).toBeInTheDocument()
})

test('a Viewer opening /alerts is told it is not available to their role', async () => {
  signedInAs('VIEWER', '/alerts')

  render(<App />)

  expect(await screen.findByRole('heading', { name: 'Not available to your role' })).toBeInTheDocument()
})

test('a direct link to a page the role cannot open says so', async () => {
  signedInAs('OPERATOR', '/users')

  render(<App />)

  expect(await screen.findByRole('heading', { name: 'Not available to your role' })).toBeInTheDocument()
  expect(fetch).not.toHaveBeenCalledWith('/api/users', expect.anything())
})

test('an Operator opening /deletion-log is told it is not available to their role', async () => {
  signedInAs('OPERATOR', '/deletion-log')

  render(<App />)

  expect(await screen.findByRole('heading', { name: 'Not available to your role' })).toBeInTheDocument()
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
  vi.unstubAllGlobals()
  answerCurrentUserWith(() => json({ email: 'admin@harvester.test', role: 'ADMIN' }))
  window.history.replaceState(null, '', '/no-such-page')
  render(<App />)
  const sidebar = await screen.findByRole('navigation', { name: 'Sidebar' })

  fireEvent.click(within(sidebar).getByRole('link', { name: 'Users' }))

  expect(window.location.pathname).toBe('/users')
  expect(await screen.findByRole('heading', { name: 'Users' })).toBeInTheDocument()
  expect(screen.queryByRole('heading', { name: 'Page not found' })).not.toBeInTheDocument()
})

test('shows who is signed in', async () => {
  render(<App />)

  expect(await screen.findByText('admin@harvester.test')).toBeInTheDocument()
  expect(fetch).toHaveBeenCalledWith('/api/me', expect.anything())
})

test('sends a signed-out user to the sign-in page', async () => {
  answerCurrentUserWith(() => new Response(null, { status: 401 }))

  render(<App />)

  await waitFor(() => expect(window.location.assign).toHaveBeenCalledWith('/login'))
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

test('shows an error when the server answers with an error', async () => {
  answerCurrentUserWith(() => new Response(null, { status: 500 }))

  render(<App />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Could not load your account')
  expect(window.location.assign).not.toHaveBeenCalled()
})

test('shows an error when the server cannot be reached', async () => {
  answerCurrentUserWith(() => { throw new TypeError('Failed to fetch') })

  render(<App />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Could not load your account')
})
