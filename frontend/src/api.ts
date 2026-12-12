// Calls to the app's own API. Every change carries the session's CSRF token.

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

// The body is whatever the endpoint answers; null when the session ended and the browser is on its way to /login.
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

async function answer(response: Response): Promise<unknown> {
  if (response.status === 401) {
    window.location.assign('/login')
    return null
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new Error(problem?.detail ?? problem?.title ?? `The server answered ${response.status}`)
  }
  return response.status === 204 ? null : response.json()
}

// Tests start each case without a token from an earlier one.
export function forgetCsrfToken(): void {
  csrf = null
}
