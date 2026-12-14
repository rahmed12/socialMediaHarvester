import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ConnectLinksTab from './ConnectLinksTab.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, render, screen, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const USABLE_LINK = {
  id: 3, brandId: 1, path: '/connect/abc123', createdAt: '2026-01-01T00:00:00Z',
  expiresAt: '2026-01-01T01:00:00Z', state: 'USABLE',
}

let links: Record<string, unknown>[]
let requests: { method: string; url: string }[]

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A stand-in for a Brand's Connect Link API, recording each change.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET' && url === '/api/brands/1/connect-links') return json(links)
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
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('an Admin creates a Connect Link on the Brand\'s Connect Links tab and can cancel it', async () => {
  render(<ConnectLinksTab brandId="1" />)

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

test('a refused change shows the server\'s message', async () => {
  vi.mocked(fetch).mockImplementation(async (input, options = {}) => {
    if (input === '/api/csrf') return json(CSRF)
    if ((options.method ?? 'GET') === 'GET') return json([])
    return json({ detail: 'Only Admins create Connect Links' }, 403)
  })
  render(<ConnectLinksTab brandId="1" />)

  fireEvent.click(screen.getByRole('button', { name: 'Create Connect Link' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('Only Admins create Connect Links')
  expect(screen.getByRole('alert')).toHaveClass('error')
})
