import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import BrandsPage from './BrandsPage.jsx'
import BrandPage from './BrandPage.jsx'
import HandlesPage from './HandlesPage.jsx'
import { forgetCsrfToken } from './api.js'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}

let brands
let handles
let requests
let refusal

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A small stand-in for the Brands and Handles API: it records each change and answers like the server.
function fakeServer() {
  return vi.fn(async (url, options = {}) => {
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
    requests.push({ method, url, body: options.body && JSON.parse(options.body) })
    if (refusal) return json({ status: refusal.status, detail: refusal.detail }, refusal.status)
    if (method === 'POST' && url === '/api/brands') {
      brands = [...brands, { id: 2, name: JSON.parse(options.body).name, platforms: [] }]
      return json({ id: 2, name: JSON.parse(options.body).name }, 201)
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
})

test('the Brands list shows Handles per Platform, how many are Authorized, and a Stopped chip', async () => {
  render(<BrandsPage canChange={false} />)

  const link = await screen.findByRole('link', { name: 'NBA' })
  expect(link).toHaveAttribute('href', '/brands/1')
  const row = link.closest('tr')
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

  const row = (await screen.findByRole('link', { name: 'NBA' })).closest('tr')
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

test('an Admin adds a YouTube Handle on the Brand page', async () => {
  render(<BrandPage brandId="1" canChange />)
  await screen.findByRole('heading', { name: 'NBA' })

  const form = screen.getByRole('form', { name: 'Add Handle' })
  await waitFor(() => expect(within(form).getByRole('combobox')).toHaveValue('youtube'))
  fireEvent.change(within(form).getByLabelText('Handle name'), { target: { value: '@NBA' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Add Handle' }))

  const panel = screen.getByRole('tabpanel', { name: 'Handles' })
  expect(await within(panel).findByRole('cell', { name: '@NBA' })).toBeInTheDocument()
  expect(requests).toEqual([
    { method: 'POST', url: '/api/brands/1/handles', body: { platform: 'youtube', name: '@NBA' } },
  ])
})

test('a Handle name the Platform does not know shows the server\'s message', async () => {
  refusal = { status: 400, detail: 'YouTube has no Handle with this name' }
  render(<BrandPage brandId="1" canChange />)
  await screen.findByRole('heading', { name: 'NBA' })

  const form = screen.getByRole('form', { name: 'Add Handle' })
  fireEvent.change(within(form).getByLabelText('Handle name'), { target: { value: '@typo' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Add Handle' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('YouTube has no Handle with this name')
})

test('a Viewer sees a Brand\'s Handles but cannot change them', async () => {
  handles = [NBA_HANDLE]
  render(<BrandPage brandId="1" canChange={false} />)

  expect(await screen.findByRole('cell', { name: '@NBA' })).toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Add Handle' })).not.toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Rename Brand' })).not.toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Remove/ })).not.toBeInTheDocument()
})

test('the Handles screen lists every Handle with its Brand and Platform', async () => {
  handles = [NBA_HANDLE]
  render(<HandlesPage canChange={false} />)

  const row = (await screen.findByRole('cell', { name: '@NBA' })).closest('tr')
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

  const row = (await screen.findByRole('cell', { name: '@NBA' })).closest('tr')
  expect(within(row).getByText('Stopped')).toBeInTheDocument()
  fireEvent.click(within(row).getByRole('button', { name: 'Restart @NBA' }))

  await waitFor(() => expect(requests).toEqual([{ method: 'POST', url: '/api/handles/7/restart', body: undefined }]))
})

test('a Viewer sees a Stopped Handle on the Brand page but cannot restart it', async () => {
  handles = [{ ...NBA_HANDLE, status: 'STOPPED' }]
  render(<BrandPage brandId="1" canChange={false} canRestart={false} />)

  const row = (await screen.findByRole('cell', { name: '@NBA' })).closest('tr')
  expect(within(row).getByText('Stopped')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: /Restart/ })).not.toBeInTheDocument()
})

test('an Operator starts a Manual Run on the Brand, on all its Platforms or on one', async () => {
  handles = [NBA_HANDLE]
  render(<BrandPage brandId="1" canChange={false} canRestart />)

  fireEvent.click(await screen.findByRole('button', { name: 'Start Manual Run for this Brand' }))
  const form = await screen.findByRole('form', { name: 'Start Manual Run for this Brand' })
  expect(await within(form).findByText(/YouTube: 1 Handle, expected cost 4 units/)).toBeInTheDocument()
  fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))
  expect(await screen.findByRole('status')).toHaveTextContent('Queued 1 Collection Run')

  fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run for this Brand' }))
  const again = await screen.findByRole('form', { name: 'Start Manual Run for this Brand' })
  fireEvent.change(within(again).getByLabelText('Platform'), { target: { value: 'youtube' } })
  fireEvent.click(within(again).getByRole('button', { name: 'Queue Manual Run' }))

  await waitFor(() => expect(requests.filter((request) => request.method === 'POST')).toEqual([
    { method: 'POST', url: '/api/manual-runs', body: { brandId: 1 } },
    { method: 'POST', url: '/api/manual-runs', body: { brandId: 1, platform: 'youtube' } },
  ]))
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
