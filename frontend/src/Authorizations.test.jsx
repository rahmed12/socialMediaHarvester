import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import AuthorizationsPage from './AuthorizationsPage.jsx'
import BrandPage from './BrandPage.jsx'
import HandlePage from './HandlePage.jsx'
import HandlesPage from './HandlesPage.jsx'
import { forgetCsrfToken } from './api.js'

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

let links
let authorizations
let handles
let requests

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A stand-in for the Connect Link, Handle and Authorization API, recording each change.
function fakeServer() {
  return vi.fn(async (url, options = {}) => {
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

test('an Admin creates a Connect Link on the Brand\'s Connect Links tab and can cancel it', async () => {
  render(<BrandPage brandId="1" canChange />)
  await screen.findByRole('heading', { name: 'NBA' })

  fireEvent.click(screen.getByRole('tab', { name: 'Connect Links' }))
  const panel = screen.getByRole('tabpanel', { name: 'Connect Links' })
  fireEvent.click(within(panel).getByRole('button', { name: 'Create Connect Link' }))

  const address = await within(panel).findByRole('textbox', { name: 'Connect Link 3' })
  expect(address).toHaveValue(`${window.location.origin}/connect/abc123`)
  expect(within(panel).getByText('Usable')).toBeInTheDocument()

  fireEvent.click(within(panel).getByRole('button', { name: 'Cancel link 3' }))
  expect(await within(panel).findByText('Cancelled')).toBeInTheDocument()
  expect(requests).toEqual([
    { method: 'POST', url: '/api/brands/1/connect-links' },
    { method: 'DELETE', url: '/api/connect-links/3' },
  ])
})

test('a Viewer has no Connect Links tab', async () => {
  render(<BrandPage brandId="1" canChange={false} />)
  await screen.findByRole('heading', { name: 'NBA' })

  expect(screen.queryByRole('tab', { name: 'Connect Links' })).not.toBeInTheDocument()
})

test('Handle tables show an Authorized badge', async () => {
  render(<HandlesPage canChange={false} />)

  const link = await screen.findByRole('link', { name: '@nba' })
  expect(link).toHaveAttribute('href', '/handles/7')
  expect(within(link.closest('td')).getByText('Authorized')).toBeInTheDocument()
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
  const past = within(panel).getByRole('cell', { name: 'Replaced' }).closest('tr')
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
  expect(within(expired.closest('td')).getByText('Needs reconnect')).toBeInTheDocument()
  const revoked = screen.getByRole('link', { name: '@nbahistory' })
  expect(within(revoked.closest('td')).getByText('Revoked')).toBeInTheDocument()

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

test('the Authorizations & Connect Links screen lists every Authorization with Disconnect and every link', async () => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-01-03T00:00:00Z'))
  authorizations = [EXPIRED_AUTHORIZATION]
  links = [{ ...USABLE_LINK, brandName: 'NBA' }]
  render(<AuthorizationsPage />)

  const table = await screen.findByRole('table', { name: 'Authorizations' })
  const row = within(table).getByRole('link', { name: '@wnba' }).closest('tr')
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
