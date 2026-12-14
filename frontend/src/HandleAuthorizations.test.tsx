import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import HandlePage from './HandlePage.tsx'
import HandlesPage from './HandlesPage.tsx'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

// The Handle screens' Authorization cases (the Authorizations screen's own are in Authorizations.test.tsx).
const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const AUTHORIZED_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@nba', status: 'ACTIVE', authorized: true,
  authorization: 'AUTHORIZED',
}
const EXPIRED_HANDLE = {
  ...AUTHORIZED_HANDLE, id: 8, name: '@wnba', platformAccountId: 'UCwnba', authorized: false,
  authorization: 'NEEDS_RECONNECT',
}
const REVOKED_HANDLE = {
  ...AUTHORIZED_HANDLE, id: 9, name: '@nbahistory', platformAccountId: 'UChistory', authorized: false,
  authorization: 'REVOKED',
}
const PLAIN_HANDLE = {
  ...AUTHORIZED_HANDLE, id: 10, name: '@nbatv', platformAccountId: 'UCnbatv', authorized: false,
  authorization: null,
}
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

let links: (typeof USABLE_LINK)[]
let authorizations: Record<string, unknown>[]
let handles: object[]
let requests: { method: string; url: string }[]

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A stand-in for the Connect Link, Handle and Authorization API, recording each change.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url === '/api/brands/1') return json({ id: 1, name: 'NBA' })
      if (url === '/api/brands/1/handles' || url === '/api/handles') return json(handles)
      if (url === '/api/authorizations') return json(authorizations)
      if (url === '/api/connect-links') return json(links)
      if (url === '/api/platforms') return json([{ key: 'youtube', name: 'YouTube', enabled: true }])
      if (url === '/api/brands/1/connect-links') return json(links)
      if (url === '/api/handles/7') return json(AUTHORIZED_HANDLE)
      if (url === '/api/handles/7/authorizations') return json(authorizations)
    }
    requests.push({ method, url })
    if (method === 'POST' && url === '/api/brands/1/connect-links') {
      links = [USABLE_LINK, ...links]
      return json(USABLE_LINK, 201)
    }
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
  handles = [AUTHORIZED_HANDLE]
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

test('Handle tables show an Authorized badge', async () => {
  render(<HandlesPage canChange={false} />)

  const link = await screen.findByRole('link', { name: '@nba' })
  expect(link).toHaveAttribute('href', '/handles/7')
  expect(within(present(link.closest('td'))).getByText('Authorized')).toBeInTheDocument()
})

test('the Authorization tab shows the Active Authorization, who granted it and past ones', async () => {
  authorizations = [
    {
      id: 2, state: 'ACTIVE', grantedByUserId: '1102', grantedByName: 'Jane Owner',
      grantedAt: '2026-01-02T00:00:00Z', endedAt: null, lastVerifiedAt: null, linkBrandName: 'Basketball',
      keptUnderAnotherBrand: true,
    },
    {
      id: 1, state: 'REPLACED', grantedByUserId: '9001', grantedByName: 'Old Owner',
      grantedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-02T00:00:00Z', linkBrandName: 'NBA',
      keptUnderAnotherBrand: false,
    },
  ]
  render(<HandlePage handleId="7" />)
  fireEvent.click(screen.getByRole('tab', { name: 'Authorization' }))

  const panel = screen.getByRole('tabpanel', { name: 'Authorization' })
  expect(await within(panel).findByText(/Jane Owner \(1102\)/)).toBeInTheDocument()
  expect(within(panel).getByText('Active')).toBeInTheDocument()
  expect(within(panel).getByText('Last verified by a Collection Run: not yet.')).toBeInTheDocument()
  expect(within(panel).getByRole('note')).toHaveTextContent('Granted through a Connect Link for Basketball')
  const past = present(within(panel).getByRole('cell', { name: 'Replaced' }).closest('tr'))
  expect(within(past).getByText('Old Owner (9001)')).toBeInTheDocument()
})

test('a Handle without an Active Authorization says it gets Public Data only', async () => {
  render(<HandlePage handleId="7" />)
  fireEvent.click(screen.getByRole('tab', { name: 'Authorization' }))

  await waitFor(() => expect(screen.getByText('No Active Authorization: Public Data only.')).toBeInTheDocument())
})

test('Handle tables show Needs reconnect and Revoked badges and filter to the Handles that need a reconnect', async () => {
  handles = [AUTHORIZED_HANDLE, EXPIRED_HANDLE, REVOKED_HANDLE, PLAIN_HANDLE]
  render(<HandlesPage canChange={false} />)

  const expired = await screen.findByRole('link', { name: '@wnba' })
  expect(within(present(expired.closest('td'))).getByText('Needs reconnect')).toBeInTheDocument()
  const revoked = screen.getByRole('link', { name: '@nbahistory' })
  expect(within(present(revoked.closest('td'))).getByText('Revoked')).toBeInTheDocument()

  fireEvent.click(screen.getByRole('checkbox', { name: 'Needs reconnect only' }))

  expect(screen.getByRole('link', { name: '@wnba' })).toBeInTheDocument()
  expect(screen.queryByRole('link', { name: '@nba' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: '@nbahistory' })).not.toBeInTheDocument()
  expect(screen.queryByRole('link', { name: '@nbatv' })).not.toBeInTheDocument()
})

test('the Authorization tab shows the countdown from Expired to Revoked', async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-01-03T00:00:00Z'))
  authorizations = [EXPIRED_AUTHORIZATION]
  render(<HandlePage handleId="7" />)
  fireEvent.click(screen.getByRole('tab', { name: 'Authorization' }))

  const panel = screen.getByRole('tabpanel', { name: 'Authorization' })
  expect(await within(panel).findByText('Expired')).toBeInTheDocument()
  expect(within(panel).getByRole('note')).toHaveTextContent(
    'Becomes Revoked in 20 days unless the owner reconnects through a new Connect Link.',
  )
})
