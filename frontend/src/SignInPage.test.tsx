import { fireEvent, present, render, screen, waitFor } from './ui/testing.ts'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import SignInPage from './SignInPage.tsx'

const CSRF = { headerName: 'X-XSRF-TOKEN', token: 'token-1' }

function answerSignInWith(status: number, body: string | null = null) {
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/csrf') {
      return new Response(JSON.stringify(CSRF), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    return new Response(body, { status, headers: body ? { 'Content-Type': 'application/problem+json' } : {} })
  }))
}

function problem(status: number, detail: string): string {
  return JSON.stringify({ status, title: 'Unauthorized', detail, instance: '/login' })
}

function signInWith(email: string, password: string) {
  fireEvent.input(screen.getByLabelText('Email'), { target: { value: email } })
  fireEvent.input(screen.getByLabelText('Password'), { target: { value: password } })
  fireEvent.click(screen.getByRole('button', { name: 'Sign in' }))
}

beforeEach(() => {
  forgetCsrfToken()
  window.history.replaceState(null, '', '/login')
  answerSignInWith(204)
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('shows the Sign in heading and the email and password fields with their autocomplete hints', () => {
  render(<SignInPage />)

  expect(screen.getByRole('heading', { level: 1, name: 'Sign in' })).toBeInTheDocument()
  const email = screen.getByLabelText('Email')
  expect(email).toHaveAttribute('type', 'email')
  expect(email).toHaveAttribute('autocomplete', 'username')
  expect(email).toBeRequired()
  const password = screen.getByLabelText('Password')
  expect(password).toHaveAttribute('type', 'password')
  expect(password).toHaveAttribute('autocomplete', 'current-password')
  expect(password).toBeRequired()
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

test('posts the email and password with the CSRF token and opens the app', async () => {
  render(<SignInPage />)

  signInWith('admin@harvester.test', 'the-password')

  await waitFor(() => expect(window.location.pathname).toBe('/'))
  const [, request] = present(vi.mocked(fetch).mock.calls.find(([url]) => url === '/login'))
  expect(request?.method).toBe('POST')
  expect(new Headers(request?.headers).get('X-XSRF-TOKEN')).toBe('token-1')
  expect(new Headers(request?.headers).get('Content-Type')).toBe('application/x-www-form-urlencoded')
  const form = new URLSearchParams(String(request?.body))
  expect(form.get('username')).toBe('admin@harvester.test')
  expect(form.get('password')).toBe('the-password')
})

test('says "Wrong email or password." in an alert when sign-in answers 401 with that problem', async () => {
  answerSignInWith(401, problem(401, 'Wrong email or password.'))
  render(<SignInPage />)

  signInWith('admin@harvester.test', 'not-the-password')

  expect(await screen.findByRole('alert')).toHaveTextContent('Wrong email or password.')
  expect(window.location.pathname).toBe('/login')
  expect(window.location.search).toBe('')
})

test('shows the wording of the server\'s problem, not wording of its own', async () => {
  answerSignInWith(401, problem(401, 'The server says no.'))
  render(<SignInPage />)

  signInWith('admin@harvester.test', 'not-the-password')

  expect(await screen.findByRole('alert')).toHaveTextContent(/^The server says no\.$/)
})

test('shows the problem\'s title when it has no detail', async () => {
  answerSignInWith(503, JSON.stringify({ status: 503, title: 'Service Unavailable' }))
  render(<SignInPage />)

  signInWith('admin@harvester.test', 'the-password')

  expect(await screen.findByRole('alert')).toHaveTextContent(/^Service Unavailable$/)
})

test('says it could not sign in when the server fails without a problem body', async () => {
  answerSignInWith(500)
  render(<SignInPage />)

  signInWith('admin@harvester.test', 'the-password')

  expect(await screen.findByRole('alert')).toHaveTextContent('Could not sign in. Try again.')
  expect(screen.queryByText('Wrong email or password.')).not.toBeInTheDocument()
})

test('says "You have been signed out." as a status after signing out', () => {
  window.history.replaceState(null, '', '/login?logout')

  render(<SignInPage />)

  expect(screen.getByRole('status')).toHaveTextContent('You have been signed out.')
  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})

test('renders nothing from the URL as HTML', () => {
  window.history.replaceState(null, '', '/login?logout=<img src=x onerror=alert(1)>&error=<b>bold</b>')

  const { container } = render(<SignInPage />)

  expect(container.querySelector('img, b, script')).toBeNull()
  expect(container.textContent).not.toContain('onerror')
  expect(container.textContent).not.toContain('bold')
  expect(screen.getByRole('status')).toHaveTextContent(/^You have been signed out\.$/)
})
