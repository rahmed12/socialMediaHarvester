import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import AuthorizationsPage from './AuthorizationsPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const EXPIRED_AUTHORIZATION = {
  id: 5, handleId: 8, handleName: '@wnba', brandId: 1, brandName: 'NBA', platform: 'youtube',
  platformName: 'YouTube', state: 'EXPIRED', grantedByUserId: '1102', grantedByName: 'Jane Owner',
  grantedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-02T00:00:00Z', lastVerifiedAt: null, revokedAt: null,
  revokesAt: '2026-01-23T00:00:00Z', linkBrandName: 'NBA', keptUnderAnotherBrand: false,
}
const REFUSED_TOKEN =
  'Meta no longer accepts this Authorization\'s token. Reconnect the Handle through a new Connect Link.'
const USABLE_LINK = {
  id: 3, brandId: 1, path: '/connect/abc123', createdAt: '2026-01-01T00:00:00Z',
  expiresAt: '2026-01-01T01:00:00Z', state: 'USABLE',
}

let links: Record<string, unknown>[]
let authorizations: Record<string, unknown>[]
let requests: { method: string; url: string }[]

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A stand-in for the Authorization and Connect Link API, recording each change.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url === '/api/authorizations') return json(authorizations)
      if (url === '/api/connect-links') return json(links)
    }
    requests.push({ method, url })
    if (method === 'DELETE') {
      links = links.map((link) => ({ ...link, state: 'CANCELLED' }))
    }
    if (method === 'POST' && url === '/api/authorizations/6/reactivation') {
      return json({ detail: REFUSED_TOKEN }, 409)
    }
    if (method === 'POST' && url.endsWith('/reactivation')) {
      authorizations = authorizations.map((authorization) => ({
        ...authorization, state: 'ACTIVE', endedAt: null, revokedAt: null, canTurnBackOn: false,
      }))
    }
    if (method === 'POST' && url.endsWith('/disconnection')) {
      authorizations = authorizations.map((authorization) => ({
        ...authorization, state: 'REVOKED', revokedAt: '2026-01-03T00:00:00Z', revokesAt: null,
      }))
    }
    return new Response(null, { status: 204 })
  })
}

beforeEach(() => {
  forgetCsrfToken()
  links = []
  authorizations = []
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

test('the Authorizations & Connect Links screen lists every Authorization with Disconnect and every link', async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-01-03T00:00:00Z'))
  authorizations = [EXPIRED_AUTHORIZATION]
  links = [{ ...USABLE_LINK, brandName: 'NBA' }]
  render(<AuthorizationsPage />)

  const table = await screen.findByRole('table', { name: 'Authorizations' })
  const row = present((await within(table).findByRole('link', { name: '@wnba' })).closest('tr'))
  expect(within(row).getByText('NBA')).toBeInTheDocument()
  expect(within(row).getByText('Expired')).toBeInTheDocument()
  expect(within(row).getByText(/Revoked in 20 days/)).toBeInTheDocument()
  const linkTable = screen.getByRole('table', { name: 'Connect Links' })
  expect(within(linkTable).getByText('NBA')).toBeInTheDocument()
  expect(within(linkTable).getByText('Usable')).toBeInTheDocument()

  fireEvent.click(within(row).getByRole('button', { name: 'Disconnect @wnba' }))

  expect(await within(table).findByText('Revoked')).toBeInTheDocument()
  expect(within(table).queryByRole('button', { name: 'Disconnect @wnba' })).not.toBeInTheDocument()
  expect(requests).toEqual([{ method: 'POST', url: '/api/authorizations/5/disconnection' }])
})

test('an Admin turns a Revoked Meta Authorization that kept its token back on', async () => {
  authorizations = [{
    ...EXPIRED_AUTHORIZATION, id: 4, handleName: '@nba', platform: 'instagram', platformName: 'Instagram',
    state: 'REVOKED', revokedAt: '2026-01-02T00:00:00Z', revokesAt: null, canTurnBackOn: true,
  }]
  render(<AuthorizationsPage />)
  const table = await screen.findByRole('table', { name: 'Authorizations' })

  fireEvent.click(await within(table).findByRole('button', { name: 'Turn @nba back on' }))

  expect(await within(table).findByText('Active')).toBeInTheDocument()
  expect(within(table).queryByRole('button', { name: 'Turn @nba back on' })).not.toBeInTheDocument()
  expect(requests).toEqual([{ method: 'POST', url: '/api/authorizations/4/reactivation' }])
})

test('a token Meta no longer accepts is not turned back on, and the Admin is told to reconnect', async () => {
  authorizations = [
    {
      ...EXPIRED_AUTHORIZATION, id: 6, handleName: '@nba', platform: 'facebook', platformName: 'Facebook',
      state: 'REVOKED', revokedAt: '2026-01-02T00:00:00Z', revokesAt: null, canTurnBackOn: true,
    },
    {
      ...EXPIRED_AUTHORIZATION, id: 7, handleName: '@nbatv', state: 'REVOKED', revokedAt: '2026-01-02T00:00:00Z',
      revokesAt: null, canTurnBackOn: false,
    },
  ]
  render(<AuthorizationsPage />)
  const table = await screen.findByRole('table', { name: 'Authorizations' })

  fireEvent.click(await within(table).findByRole('button', { name: 'Turn @nba back on' }))

  expect(await screen.findByRole('alert')).toHaveTextContent(REFUSED_TOKEN)
  expect(within(table).queryByRole('button', { name: 'Turn @nbatv back on' })).not.toBeInTheDocument()
})
