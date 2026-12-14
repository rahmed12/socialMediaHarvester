export function brandPath(brandId: number | string): string {
  return `/brands/${brandId}`
}

export function handlePath(handleId: number | string): string {
  return `/handles/${handleId}`
}

// Brands, Handles and the like are numbered; any other text where a page path has an id is no page.
export function isId(text: string): boolean {
  return /^\d+$/.test(text)
}

// The sign-in page, carrying the page that was asked for (path and query) as ?next= so sign-in can return to it.
export function signInPath(askedFor: string): string {
  return askedFor === '/' ? SIGN_IN_PATH : `${SIGN_IN_PATH}?${new URLSearchParams({ next: askedFor })}`
}

// Where sign-in goes: the ?next= of `search` when it is a path in this app, else the start page. Anything else, such
// as another site ("//host", "/\host", "https:"), is ignored, so a link to the sign-in page can't send the user away.
export function returnPath(search: string): string {
  const next = new URLSearchParams(search).get('next')
  if (!next || !/^\/(?![/\\])/.test(next) || /[\s\u0000-\u001f\u007f\\]/.test(next)) return '/'
  const url = new URL(next, window.location.origin)
  return url.origin === window.location.origin ? `${url.pathname}${url.search}` : '/'
}

// Page paths the app's code goes to or checks for by name; the rest are only in the page list (pages.tsx).
export const START_PATH = '/'
export const BRANDS_PATH = '/brands'
export const HANDLES_PATH = '/handles'
export const ALERTS_PATH = '/alerts'

export const SIGN_IN_PATH = '/login'

// The sign-in page saying the user has been signed out.
export const SIGNED_OUT_PATH = `${SIGN_IN_PATH}?logout`

// The pages the server sends an account owner back to from the Platform: the accounts to choose, or why none were.
export const CONNECT_ACCOUNTS_PATH = '/connect/accounts'
export const CONNECT_PROBLEM_PATH = '/connect/problem'

// The page a Connect Link opens for an account owner.
export function connectLinkPath(linkToken: string): string {
  return `/connect/${encodeURIComponent(linkToken)}`
}
