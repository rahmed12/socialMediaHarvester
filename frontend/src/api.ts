// Calls to the app's own API, and signing in and out. Every change carries the session's CSRF token.
import { navigate } from './ui/router.tsx'
import { SIGN_IN_PATH, signInPath } from './paths.ts'

interface CsrfToken {
  headerName: string
  token: string
}

// Spring Security's sign-out endpoint; its sign-in endpoint takes the form at the sign-in page's own path.
const SIGN_OUT_URL = '/logout'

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

type Method = 'POST' | 'PUT' | 'DELETE'

// `any`: as for getJson, the screen declares the shape of the answer.
export async function send(method: Method, url: string, body?: unknown): Promise<any> {
  const json = body === undefined ? undefined : { contentType: 'application/json', content: JSON.stringify(body) }
  return answer(await sendWithCsrfToken(method, url, json))
}

interface RequestBody {
  contentType: string
  content: string
}

// The one path every change takes to the server, so none goes without the CSRF token.
async function sendWithCsrfToken(method: Method, url: string, body?: RequestBody): Promise<Response> {
  const { headerName, token } = await csrfToken()
  const headers: Record<string, string> = { Accept: 'application/json', [headerName]: token }
  if (body) headers['Content-Type'] = body.contentType
  return fetch(url, { method, headers, body: body?.content })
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
  if (!response.ok) throw await failureOf(response)
  return response.status === 204 ? null : response.json()
}

async function failureOf(response: Response): Promise<ApiError> {
  const problem: Problem | null = await response.json().catch(() => null)
  return new ApiError(problem?.detail ?? problem?.title ?? `The server answered ${response.status}`, problem)
}

// The backend's wording for a failure when its problem body has one. A failure without it (the network, or an error
// page from outside the app's API) gets the screen's own wording instead of "The server answered 500".
export function wordingOf(failure: unknown, otherwise: string): string {
  const problem = failure instanceof ApiError ? failure.problem : null
  return problem?.detail ?? problem?.title ?? otherwise
}

// Spring Security's form sign-in reads a form, not JSON. Its 401 is a refused email or password, not an ended
// session, so it is thrown as the problem rather than sending the user to the sign-in page they are on. The
// signed-in session gets its own CSRF token, so the next change asks for it again.
export async function signIn(email: string, password: string): Promise<void> {
  const form = new URLSearchParams({ username: email, password })
  const response = await sendWithCsrfToken('POST', SIGN_IN_PATH,
    { contentType: 'application/x-www-form-urlencoded', content: form.toString() })
  if (!response.ok) throw await failureOf(response)
  forgetCsrfToken()
}

// The CSRF token belongs to the session, so it is forgotten whether or not sign-out ended the session.
export async function signOut(): Promise<void> {
  const response = await sendWithCsrfToken('POST', SIGN_OUT_URL)
  forgetCsrfToken()
  if (!response.ok) throw await failureOf(response)
}

// Tests start each case without a token from an earlier one.
export function forgetCsrfToken(): void {
  csrf = null
}
