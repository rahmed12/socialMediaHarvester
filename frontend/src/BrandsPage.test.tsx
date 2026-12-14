import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import BrandsPage from './BrandsPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }

interface Recorded {
  method: string
  url: string
  body?: unknown
}

let brands: unknown[]
let requests: Recorded[]

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A small stand-in for the Brands API: it records each change and answers like the server.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET' && url === '/api/brands') return json(brands)
    const body = options.body ? JSON.parse(options.body as string) : undefined
    requests.push({ method, url, body })
    if (method === 'POST' && url === '/api/brands') {
      brands = [...brands, { id: 2, name: body.name, platforms: [] }]
      return json({ id: 2, name: body.name }, 201)
    }
    return new Response(null, { status: 204 })
  })
}

beforeEach(() => {
  forgetCsrfToken()
  brands = [{
    id: 1, name: 'NBA',
    platforms: [{
      platform: 'youtube', platformName: 'YouTube', handles: 2, authorized: 0, stopped: 1, needsReconnect: 0, revoked: 0,
    }],
  }]
  requests = []
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('a Brand\'s link opens its page without loading a page', async () => {
  render(<BrandsPage canChange={false} />)

  const clicked = fireEvent.click(await screen.findByRole('link', { name: 'NBA' }))

  expect(clicked).toBe(false)
  expect(window.location.pathname).toBe('/brands/1')
})

test('the Brands list shows Handles per Platform, how many are Authorized, and a Stopped chip', async () => {
  render(<BrandsPage canChange={false} />)

  const link = await screen.findByRole('link', { name: 'NBA' })
  expect(link).toHaveAttribute('href', '/brands/1')
  const row = present(link.closest('tr'))
  expect(within(row).getByText(/YouTube: 2 Handles, 0 Authorized/)).toBeInTheDocument()
  expect(within(row).getByText('1 Stopped')).toBeInTheDocument()
  expect(within(row).queryByText(/reconnect|Revoked/)).not.toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Add Brand' })).not.toBeInTheDocument()
})

test('the Brands list shows a chip for Handles whose Authorization needs a reconnect or was revoked', async () => {
  brands = [{
    id: 1, name: 'NBA',
    platforms: [{
      platform: 'youtube', platformName: 'YouTube', handles: 3, authorized: 0, stopped: 0,
      needsReconnect: 2, revoked: 1,
    }],
  }]
  render(<BrandsPage canChange={false} />)

  const row = present((await screen.findByRole('link', { name: 'NBA' })).closest('tr'))
  expect(within(row).getByText('2 Need reconnect')).toBeInTheDocument()
  expect(within(row).getByText('1 Revoked')).toBeInTheDocument()
  expect(within(row).queryByText(/Stopped/)).not.toBeInTheDocument()
})

test('an Admin adds a Brand', async () => {
  render(<BrandsPage canChange />)
  await screen.findByRole('link', { name: 'NBA' })

  const form = screen.getByRole('form', { name: 'Add Brand' })
  fireEvent.change(within(form).getByLabelText('Name'), { target: { value: 'adidas' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Add Brand' }))

  expect(await screen.findByRole('link', { name: 'adidas' })).toBeInTheDocument()
  expect(requests).toEqual([{ method: 'POST', url: '/api/brands', body: { name: 'adidas' } }])
})
