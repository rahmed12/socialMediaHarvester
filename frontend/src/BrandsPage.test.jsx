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
    }
    requests.push({ method, url, body: options.body && JSON.parse(options.body) })
    if (refusal) return json({ status: refusal.status, detail: refusal.detail }, refusal.status)
    if (method === 'POST' && url === '/api/brands') {
      brands = [...brands, { id: 2, name: JSON.parse(options.body).name, platforms: [] }]
      return json({ id: 2, name: JSON.parse(options.body).name }, 201)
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
    platforms: [{ platform: 'youtube', platformName: 'YouTube', handles: 2, authorized: 0, stopped: 1 }],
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
  expect(screen.queryByRole('form', { name: 'Add Brand' })).not.toBeInTheDocument()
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
