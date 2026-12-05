// Calls to the app's own API. Every change carries the session's CSRF token.

let csrf = null

async function csrfToken() {
  if (!csrf) {
    const response = await fetch('/api/csrf', { headers: { Accept: 'application/json' } })
    if (!response.ok) {
      throw new Error(`/api/csrf answered ${response.status}`)
    }
    csrf = await response.json()
  }
  return csrf
}

export async function getJson(url) {
  const response = await fetch(url, { headers: { Accept: 'application/json' } })
  return answer(response)
}

export async function send(method, url, body) {
  const { headerName, token } = await csrfToken()
  const response = await fetch(url, {
    method,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json', [headerName]: token },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  return answer(response)
}

async function answer(response) {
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
export function forgetCsrfToken() {
  csrf = null
}
