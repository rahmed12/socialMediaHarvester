import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import UsersPage from './UsersPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }

interface User {
  id: number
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
      const { username, role } = JSON.parse(String(options.body))
      const added = { id: users.length + 1, username, role, disabled: false }
      users = [...users, added]
      return json(added, 201)
    }
    const id = Number(url.split('/')[3])
    if (url.endsWith('/disable')) users = users.map((u) => (u.id === id ? { ...u, disabled: true } : u))
    if (url.endsWith('/username')) {
      users = users.map((u) => (u.id === id ? { ...u, username: JSON.parse(String(options.body)).username } : u))
    }
    if (url.endsWith('/role')) {
      users = users.map((u) => (u.id === id ? { ...u, role: JSON.parse(String(options.body)).role } : u))
    }
    return url.endsWith('/password') ? new Response(null, { status: 204 }) : json(users.find((u) => u.id === id))
  })
}

beforeEach(() => {
  forgetCsrfToken()
  users = [
    { id: 1, username: 'first.admin', role: 'ADMIN', disabled: false },
    { id: 2, username: 'viewer', role: 'VIEWER', disabled: false },
  ]
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

function rowOf(username: string): HTMLElement {
  return present(screen.getByRole('cell', { name: username }).closest('tr'))
}

test('lists every user by username with role and status, and links to Actuator', async () => {
  render(<UsersPage />)

  expect(await screen.findByRole('cell', { name: 'viewer' })).toBeInTheDocument()
  expect(screen.getByRole('cell', { name: 'first.admin' })).toBeInTheDocument()
  expect(screen.getByRole('columnheader', { name: 'Username' })).toBeInTheDocument()
  expect(within(rowOf('viewer')).getByRole('combobox', { name: 'Role of viewer' })).toHaveValue('VIEWER')
  expect(within(rowOf('viewer')).getByText('Active')).toBeInTheDocument()
  expect(screen.queryByRole('columnheader', { name: 'Email' })).not.toBeInTheDocument()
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

  expect(await screen.findByRole('cell', { name: 'New.User' })).toBeInTheDocument()
  expect(screen.getByRole('table')).not.toHaveTextContent('@')
  expect(requests).toEqual([{
    method: 'POST',
    url: '/api/users',
    headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'csrf-token' }),
    body: { email: 'new@harvester.test', username: 'New.User', temporaryPassword: 'temporary-pass-1', role: 'OPERATOR' },
  }])
})

test('changes a role', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })

  fireEvent.change(screen.getByRole('combobox', { name: 'Role of viewer' }), { target: { value: 'ADMIN' } })

  await waitFor(() => expect(screen.getByRole('combobox', { name: 'Role of viewer' })).toHaveValue('ADMIN'))
  expect(requests[0]).toMatchObject({ method: 'PUT', url: '/api/users/2/role', body: { role: 'ADMIN' } })
})

test('resets a password', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })
  const form = screen.getByRole('form', { name: 'Reset password of viewer' })

  fireEvent.change(within(form).getByLabelText('New temporary password'), { target: { value: 'another-temp-12' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Reset password' }))

  await waitFor(() => expect(requests).toHaveLength(1))
  expect(requests[0]).toMatchObject({
    method: 'PUT', url: '/api/users/2/password', body: { temporaryPassword: 'another-temp-12' },
  })
})

test('disables a user', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })

  fireEvent.click(screen.getByRole('button', { name: 'Disable viewer' }))

  expect(await within(rowOf('viewer')).findByText('Disabled')).toBeInTheDocument()
  expect(requests[0]).toMatchObject({ method: 'POST', url: '/api/users/2/disable' })
  expect(screen.queryByRole('button', { name: 'Disable viewer' })).not.toBeInTheDocument()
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

function rename(from: string, to: string) {
  const form = screen.getByRole('form', { name: `Rename ${from}` })
  fireEvent.change(within(form).getByLabelText('New username'), { target: { value: to } })
  fireEvent.click(within(form).getByRole('button', { name: 'Rename' }))
}

test('renames a user, sending the CSRF token, and lists them by the new name', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })

  rename('viewer', 'night.shift')

  expect(await screen.findByRole('cell', { name: 'night.shift' })).toBeInTheDocument()
  expect(screen.queryByRole('cell', { name: 'viewer' })).not.toBeInTheDocument()
  expect(screen.getByRole('form', { name: 'Rename night.shift' })).toBeInTheDocument()
  expect(requests).toEqual([{
    method: 'PUT',
    url: '/api/users/2/username',
    headers: expect.objectContaining({ 'X-CSRF-TOKEN': 'csrf-token' }),
    body: { username: 'night.shift' },
  }])
})

test('the New username field follows the username rules', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })
  const field = within(screen.getByRole('form', { name: 'Rename viewer' })).getByLabelText('New username')

  expect(field).toBeRequired()
  expect(field).toHaveAttribute('maxLength', '30')
  expect(field).toHaveAttribute('pattern', '[A-Za-z0-9._\\-]+')
})

test('shows why the server refused renaming to a taken username, and keeps the old name', async () => {
  render(<UsersPage />)
  await screen.findByRole('cell', { name: 'viewer' })
  vi.stubGlobal('fetch', fakeServer({ status: 409, detail: 'The username first.admin is already in use' }))

  rename('viewer', 'first.admin')

  expect(await screen.findByRole('alert')).toHaveTextContent('The username first.admin is already in use')
  expect(screen.getByRole('cell', { name: 'viewer' })).toBeInTheDocument()
})
