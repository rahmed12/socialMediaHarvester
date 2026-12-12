// Calls to the app's own API, and signing in and out. Every change carries the session's CSRF token.
import { navigate } from './ui/router.tsx'
import { signInPath } from './paths.ts'

interface CsrfToken {
  headerName: string
  token: string
}

let csrf: CsrfToken | null = null

async function csrfToken(): Promise<CsrfToken> {
  if (csrf) return csrf
  const response = await fetch('/api/csrf', { headers: { Accept: 'application/json' } })
  if (!response.ok) {
    throw new Error(`/api/csrf answered ${response.status}`)
  }
  const token: CsrfToken = await response.json()
  csrf = token
  return token
}

// The body is whatever the endpoint answers; null when the session ended and the app went to the sign-in page.
// `any`: each endpoint answers its own shape, which the screen calling it declares where it reads the fields.
export async function getJson(url: string): Promise<any> {
  const response = await fetch(url, { headers: { Accept: 'application/json' } })
  return answer(response)
}

// `any`: as for getJson, the screen declares the shape of the answer.
export async function send(method: string, url: string, body?: unknown): Promise<any> {
  const { headerName, token } = await csrfToken()
  const response = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json', [headerName]: token },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  return answer(response)
}

// The backend's problem body (RFC 9457): a status, wording for the user, and properties some endpoints add.
export interface Problem {
  status?: number
  title?: string
  detail?: string
  [property: string]: unknown
}

// A failed API call: its message is the problem's wording, and `problem` the whole body for screens that read more.
export class ApiError extends Error {
  readonly problem: Problem | null

  constructor(message: string, problem: Problem | null) {
    super(message)
    this.problem = problem
  }
}

// A 401 means the session ended: the app goes to the sign-in page, which returns to this page once signed in.
async function answer(response: Response): Promise<unknown> {
  if (response.status === 401) {
    navigate(signInPath(`${window.location.pathname}${window.location.search}`), { replace: true })
    return null
  }
  if (!response.ok) {
    const problem: Problem | null = await response.json().catch(() => null)
    throw new ApiError(problem?.detail ?? problem?.title ?? `The server answered ${response.status}`, problem)
  }
  return response.status === 204 ? null : response.json()
}

// Posts the email and password to Spring Security's form sign-in: true once signed in (204), false for a wrong email
// or password (401). The signed-in session gets its own CSRF token, so the next change asks for it again.
export async function signIn(email: string, password: string): Promise<boolean> {
  const { headerName, token } = await csrfToken()
  const response = await fetch('/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded', [headerName]: token },
    body: new URLSearchParams({ username: email, password }),
  })
  if (response.status === 401) return false
  if (!response.ok) throw new Error(`Sign-in answered ${response.status}`)
  forgetCsrfToken()
  return true
}

// Ends the session (204); its CSRF token ends with it.
export async function signOut(): Promise<void> {
  const { headerName, token } = await csrfToken()
  const response = await fetch('/logout', { method: 'POST', headers: { [headerName]: token } })
  forgetCsrfToken()
  if (!response.ok) throw new Error(`Sign-out answered ${response.status}`)
}

// Tests start each case without a token from an earlier one.
export function forgetCsrfToken(): void {
  csrf = null
}
