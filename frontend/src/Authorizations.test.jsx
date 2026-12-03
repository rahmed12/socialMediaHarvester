import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import BrandPage from './BrandPage.jsx'
import HandlePage from './HandlePage.jsx'
import HandlesPage from './HandlesPage.jsx'
import { forgetCsrfToken } from './api.js'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const AUTHORIZED_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@nba', status: 'ACTIVE', authorized: true,
}
const USABLE_LINK = {
  id: 3, brandId: 1, path: '/connect/abc123', createdAt: '2026-01-01T00:00:00Z',
  expiresAt: '2026-01-01T01:00:00Z', state: 'USABLE',
}

let links
let authorizations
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
      if (url === '/api/brands/1/handles' || url === '/api/handles') return json([AUTHORIZED_HANDLE])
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
