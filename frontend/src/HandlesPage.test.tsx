import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import HandlesPage from './HandlesPage.tsx'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}

interface Request {
  method: string
  url: string
  body?: unknown
}

let brands: { id: number; name: string; platforms: object[] }[]
let handles: object[]
let requests: Request[]
let refusal: { status: number; detail: string } | null

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A small stand-in for the Brands and Handles API (BrandsPage.test.tsx has a Brands-only one): it records each change and answers like the server.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url === '/api/brands') return json(brands)
      if (url === '/api/brands/1') return json({ id: 1, name: 'NBA' })
      if (url === '/api/brands/1/handles' || url === '/api/handles') return json(handles)
      if (url === '/api/platforms') return json([{ key: 'youtube', name: 'YouTube', enabled: true }])
      if (url.startsWith('/api/manual-runs/estimate?')) {
        requests.push({ method, url })
        return json([{
          platform: 'youtube', platformName: 'YouTube', handles: 1, expectedCost: 4, handlesWithoutEstimate: 0,
          remainingReserve: 1000, remainingForManualRuns: 10000,
        }])
      }
    }
    requests.push({ method, url, body: options.body && JSON.parse(options.body as string) })
    if (refusal) return json({ status: refusal.status, detail: refusal.detail }, refusal.status)
    if (method === 'POST' && url === '/api/brands') {
      brands = [...brands, { id: 2, name: JSON.parse(options.body as string).name, platforms: [] }]
      return json({ id: 2, name: JSON.parse(options.body as string).name }, 201)
    }
    if (method === 'POST' && url === '/api/manual-runs') {
      return json([{ id: 9, handleId: 7, kind: 'MANUAL', status: 'QUEUED', trackingWindowDays: 14 }], 202)
    }
    if (method === 'POST' && url === '/api/brands/1/handles') {
      handles = [...handles, NBA_HANDLE]
      return json(NBA_HANDLE, 201)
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
  handles = []
  requests = []
  refusal = null
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('a Handle\'s link opens its page without loading a page', async () => {
  handles = [NBA_HANDLE]
  render(<HandlesPage canChange={false} />)

  const clicked = fireEvent.click(await screen.findByRole('link', { name: '@NBA' }))

  expect(clicked).toBe(false)
  expect(window.location.pathname).toBe(`/handles/${NBA_HANDLE.id}`)
})

test('the Handles screen lists every Handle with its Brand and Platform', async () => {
  handles = [NBA_HANDLE]
  render(<HandlesPage canChange={false} />)

  const row = present((await screen.findByRole('cell', { name: '@NBA' })).closest('tr'))
  expect(within(row).getByRole('link', { name: 'NBA' })).toHaveAttribute('href', '/brands/1')
  expect(within(row).getByText('YouTube')).toBeInTheDocument()
  expect(within(row).getByText('Active')).toBeInTheDocument()
})

test('an Admin removes a Handle from the Handles screen', async () => {
  handles = [NBA_HANDLE]
  render(<HandlesPage canChange />)
  await screen.findByRole('cell', { name: '@NBA' })

  fireEvent.click(screen.getByRole('button', { name: 'Remove @NBA' }))

  await waitFor(() => expect(requests).toEqual([{ method: 'DELETE', url: '/api/handles/7', body: undefined }]))
})

test('the Handles screen shows a Stopped Handle, and an Operator restarts it', async () => {
  handles = [{ ...NBA_HANDLE, status: 'STOPPED' }]
  render(<HandlesPage canChange={false} canRestart />)

  const row = present((await screen.findByRole('cell', { name: '@NBA' })).closest('tr'))
  expect(within(row).getByText('Stopped')).toBeInTheDocument()
  fireEvent.click(within(row).getByRole('button', { name: 'Restart @NBA' }))

  await waitFor(() => expect(requests).toEqual([{ method: 'POST', url: '/api/handles/7/restart', body: undefined }]))
})

test('the Handles screen offers Operators a Manual Run per Handle and on a whole Platform, Viewers neither', async () => {
  handles = [NBA_HANDLE, { ...NBA_HANDLE, id: 8, name: '@NBATV', status: 'STOPPED' }]
  const { unmount } = render(<HandlesPage canChange={false} canRestart={false} />)
  expect(await screen.findByText('@NBA')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Run @NBA' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Start Manual Run for a whole Platform' })).not.toBeInTheDocument()
  unmount()

  render(<HandlesPage canChange={false} canRestart />)
  fireEvent.click(await screen.findByRole('button', { name: 'Start Manual Run for a whole Platform' }))
  const form = await screen.findByRole('form', { name: 'Start Manual Run for a whole Platform' })
  fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))
  fireEvent.click(await screen.findByRole('button', { name: 'Run @NBA' }))
  const handleForm = await screen.findByRole('form', { name: 'Run @NBA' })
  fireEvent.click(within(handleForm).getByRole('button', { name: 'Queue Manual Run' }))

  expect(screen.queryByRole('button', { name: 'Run @NBATV' })).not.toBeInTheDocument()
  await waitFor(() => expect(requests.filter((request) => request.method === 'POST')).toEqual([
    { method: 'POST', url: '/api/manual-runs', body: { platform: 'youtube' } },
    { method: 'POST', url: '/api/manual-runs', body: { handleId: 7 } },
  ]))
})
