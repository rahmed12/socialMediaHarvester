import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import UsersPage from './UsersPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }

interface User {
  id: number
  email: string
  username: string
  role: string
  disabled: boolean
}

interface Request {
  method: string
  url: string
  headers?: HeadersInit
  body?: unknown
}

let users: User[]
let requests: Request[]

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A small stand-in for the users API: it records each change and answers like the server.
function fakeServer(refuse: { status: number; detail: string } | null = null) {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET' && url === '/api/users') return json(users)
    requests.push({ method, url, headers: options.headers, body: options.body && JSON.parse(String(options.body)) })
    if (refuse) return json({ status: refuse.status, detail: refuse.detail }, refuse.status)
    if (method === 'POST' && url === '/api/users') {
      const added = { id: users.length + 1, ...JSON.parse(String(options.body)), disabled: false }
      users = [...users, added]
      return json(added, 201)
    }
    const id = Number(url.split('/')[3])
    if (url.endsWith('/disable')) users = users.map((u) => (u.id === id ? { ...u, disabled: true } : u))
    if (url.endsWith('/role')) {
      users = users.map((u) => (u.id === id ? { ...u, role: JSON.parse(String(options.body)).role } : u))
    }
    return url.endsWith('/password') ? new Response(null, { status: 204 }) : json(users.find((u) => u.id === id))
  })
}

beforeEach(() => {
  forgetCsrfToken()
  users = [
    { id: 1, email: 'first.admin@harvester.test', username: 'first.admin', role: 'ADMIN', disabled: false },
    { id: 2, email: 'viewer@harvester.test', username: 'viewer', role: 'VIEWER', disabled: false },
  ]
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function rowOf(email: string): HTMLElement {
  return present(screen.getByRole('cell', { name: email }).closest('tr'))
}

test('lists every user with role and status, and links to Actuator', async () => {
  render(<UsersPage />)

  expect(await screen.findByRole('cell', { name: 'viewer@harvester.test' })).toBeInTheDocument()
  expect(within(rowOf('viewer@harvester.test')).getByRole('combobox')).toHaveValue('VIEWER')
  expect(within(rowOf('viewer@harvester.test')).getByText('Active')).toBeInTheDocument()
  expect(screen.getByRole('link', { name: 'Actuator' })).toHaveAttribute('href', '/actuator')
})

test('adds a user with a username, a temporary password and a role, sending the CSRF token', async () => {
  render(<UsersPage />)
  const form = screen.getByRole('form', { name: 'Add user' })

  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'new@harvester.test' } })
  fireEvent.change(within(form).getByLabelText('Username'), { target: { value: 'New.User' } })
  fireEvent.change(within(form).getByLabelText('Temporary password'), { target: { value: 'temporary-pass-1' } })
  fireEvent.change(within(form).getByRole('combobox', { name: 'Role' }), { target: { value: 'OPERATOR' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Add user' }))

  expect(await screen.findByRole('cell', { name: 'new@harvester.test' })).toBeInTheDocument()
  expect(requests).toEqual([{
    method: 'POST',
    url: '/api/users',
    headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'csrf-token' }),
    body: { email: 'new@harvester.test', username: 'New.User', temporaryPassword: 'temporary-pass-1', role: 'OPERATOR' },
  }])
})

test('changes a role', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer@harvester.test' })

  fireEvent.change(within(rowOf('viewer@harvester.test')).getByRole('combobox'), { target: { value: 'ADMIN' } })

  await waitFor(() => expect(within(rowOf('viewer@harvester.test')).getByRole('combobox')).toHaveValue('ADMIN'))
  expect(requests[0]).toMatchObject({ method: 'PUT', url: '/api/users/2/role', body: { role: 'ADMIN' } })
})

test('resets a password', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer@harvester.test' })
  const form = screen.getByRole('form', { name: 'Reset password of viewer@harvester.test' })

  fireEvent.change(within(form).getByLabelText('New temporary password'), { target: { value: 'another-temp-12' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Reset password' }))

  await waitFor(() => expect(requests).toHaveLength(1))
  expect(requests[0]).toMatchObject({
    method: 'PUT', url: '/api/users/2/password', body: { temporaryPassword: 'another-temp-12' },
  })
})

test('disables a user', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer@harvester.test' })

  fireEvent.click(screen.getByRole('button', { name: 'Disable viewer@harvester.test' }))

  expect(await within(rowOf('viewer@harvester.test')).findByText('Disabled')).toBeInTheDocument()
  expect(requests[0]).toMatchObject({ method: 'POST', url: '/api/users/2/disable' })
  expect(screen.queryByRole('button', { name: 'Disable viewer@harvester.test' })).not.toBeInTheDocument()
})

test('the Username field is required', () => {
  render(<UsersPage />)
  const form = screen.getByRole('form', { name: 'Add user' })

  expect(within(form).getByLabelText('Username')).toBeRequired()
})

test('shows why the server refused a taken username', async () => {
  vi.stubGlobal('fetch', fakeServer({ status: 409, detail: 'The username viewer is already in use' }))
  render(<UsersPage />)
  const form = screen.getByRole('form', { name: 'Add user' })

  fireEvent.change(within(form).getByLabelText('Email'), { target: { value: 'someone@harvester.test' } })
  fireEvent.change(within(form).getByLabelText('Username'), { target: { value: 'viewer' } })
  fireEvent.change(within(form).getByLabelText('Temporary password'), { target: { value: 'temporary-pass-1' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Add user' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('The username viewer is already in use')
})
