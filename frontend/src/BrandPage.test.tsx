import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import BrandPage from './BrandPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}
const USABLE_LINK = {
  id: 3, brandId: 1, path: '/connect/abc123', createdAt: '2026-01-01T00:00:00Z',
  expiresAt: '2026-01-01T01:00:00Z', state: 'USABLE',
}
const BRAND_CHARTS = [
  {
    platformKey: 'youtube', platformName: 'YouTube', days: ['2026-01-01', '2026-01-02'],
    handles: [
      {
        handleId: 7, name: '@NBA', views: [2251616, 2328612], likes: [55231, 55231], comments: [3802, 3802],
        sources: {
          views: ['PUBLIC', 'PRIVATE'], likes: ['PUBLIC', 'PRIVATE'], comments: ['PUBLIC', 'PRIVATE'],
        },
      },
      {
        handleId: 8, name: '@NBATV', views: [null, 1000], likes: [null, 10], comments: [null, 2],
        sources: { views: [null, 'PUBLIC'], likes: [null, 'PUBLIC'], comments: [null, 'PUBLIC'] },
      },
    ],
  },
]

interface Recorded {
  method: string
  url: string
  body?: unknown
}

let handles: object[]
let links: object[]
let requests: Recorded[]
let refusal: { status: number; detail: string } | null

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

// A small stand-in for the Brand, Handle, Manual Run, Connect Link and Charts API: it records each change and
// answers like the server.
function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url === '/api/brands/1') return json({ id: 1, name: 'NBA' })
      if (url === '/api/brands/1/handles') return json(handles)
      if (url === '/api/platforms') return json([{ key: 'youtube', name: 'YouTube', enabled: true }])
      if (url === '/api/brands/1/connect-links') return json(links)
      if (url === '/api/brands/1/charts') return json(BRAND_CHARTS)
      if (url.startsWith('/api/manual-runs/estimate?')) {
        requests.push({ method, url })
        return json([{
          platform: 'youtube', platformName: 'YouTube', handles: 1, expectedCost: 4, handlesWithoutEstimate: 0,
          remainingReserve: 1000, remainingForManualRuns: 10000,
        }])
      }
    }
    requests.push({ method, url, body: options.body ? JSON.parse(options.body as string) : undefined })
    if (refusal) return json({ status: refusal.status, detail: refusal.detail }, refusal.status)
    if (method === 'POST' && url === '/api/manual-runs') {
      return json([{ id: 9, handleId: 7, kind: 'MANUAL', status: 'QUEUED', trackingWindowDays: 14 }], 202)
    }
    if (method === 'POST' && url === '/api/brands/1/handles') {
      handles = [...handles, NBA_HANDLE]
      return json(NBA_HANDLE, 201)
    }
    if (method === 'POST' && url === '/api/brands/1/connect-links') {
      links = [USABLE_LINK, ...links]
      return json(USABLE_LINK, 201)
    }
    if (method === 'DELETE' && url.startsWith('/api/connect-links/')) {
      links = links.map((link) => ({ ...link, state: 'CANCELLED' }))
    }
    return new Response(null, { status: 204 })
  })
}

beforeEach(() => {
  forgetCsrfToken()
  handles = []
  links = []
  requests = []
  refusal = null
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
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

test('a Viewer sees a Stopped Handle on the Brand page but cannot restart it', async () => {
  handles = [{ ...NBA_HANDLE, status: 'STOPPED' }]
  render(<BrandPage brandId="1" canChange={false} canRestart={false} />)

  const row = present((await screen.findByRole('cell', { name: '@NBA' })).closest('tr'))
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

test('an Admin creates a Connect Link on the Brand\'s Connect Links tab and can cancel it', async () => {
  render(<BrandPage brandId="1" canChange canSendConnectLinks />)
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

test('the Brand Charts tab stacks the Handles of each Platform for the picked metric', async () => {
  render(<BrandPage brandId="1" canChange={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Charts' }))

  const chartsTab = await screen.findByRole('tabpanel', { name: 'Charts' })
  const youTube = await within(chartsTab).findByRole('figure', { name: 'YouTube: Views' })
  expect(within(youTube).getByRole('columnheader', { name: '@NBA' })).toBeInTheDocument()
  expect(within(youTube).getByRole('columnheader', { name: '@NBATV' })).toBeInTheDocument()
  expect(within(youTube).getByRole('row', { name: '2026-01-01 2251616 —' })).toBeInTheDocument()

  fireEvent.change(within(chartsTab).getByRole('combobox', { name: 'Metric' }), { target: { value: 'likes' } })

  const likes = within(chartsTab).getByRole('figure', { name: 'YouTube: Likes' })
  expect(within(likes).getByRole('row', { name: '2026-01-02 55231 10' })).toBeInTheDocument()
  expect(chartsTab).not.toHaveTextContent(/total/i)
  // @NBA became an Authorized Handle on the second day; @NBATV's first value starts its line, no switch.
  const switches = within(likes).getByRole('list', { name: '@NBA source switches' })
  expect(switches).toHaveTextContent('@NBA: Private Data from 2026-01-02')
  expect(within(likes).queryByRole('list', { name: '@NBATV source switches' })).not.toBeInTheDocument()
})
