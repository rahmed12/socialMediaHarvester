import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import RateLimitsPage from './RateLimitsPage.tsx'
import { render, screen, within } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const flags = [{
  platform: 'facebook', platformName: 'Facebook', setting: 'facebook.public-pages-enabled',
  meaning: "Pages we don't own can be added and collected (Page Public Content Access)", on: false,
}]

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/rate-limits/flags') return json(flags)
    return url === '/api/rate-limits' ? rateLimits() : json({ status: 404 }, 404)
  }))
})

function rateLimits() {
  return json([
      {
        platform: 'youtube', platformName: 'YouTube', api: 'data-api', used: 1234, cap: 10000, reserve: 1000,
        resetsAt: '2026-01-01T08:00:00Z',
      },
      {
        platform: 'youtube', platformName: 'YouTube', api: 'analytics-api', used: 12, cap: 5000, reserve: 500,
        resetsAt: '2026-01-01T08:00:00Z',
      },
    ])
}

afterEach(() => {
  vi.unstubAllGlobals()
})

test('shows used, cap and reserve per Platform and API', async () => {
  render(<RateLimitsPage />)

  expect(screen.getByRole('heading', { name: 'Rate Limits' })).toBeInTheDocument()
  const dataApi = await screen.findByRole('row', { name: /YouTube Data API/ })
  expect(within(dataApi).getByText('1,234')).toBeInTheDocument()
  expect(within(dataApi).getByText('10,000')).toBeInTheDocument()
  expect(within(dataApi).getByText('1,000')).toBeInTheDocument()
  const analyticsApi = screen.getByRole('row', { name: /YouTube Analytics API/ })
  expect(within(analyticsApi).getByText('12')).toBeInTheDocument()
  expect(within(analyticsApi).getByText('5,000')).toBeInTheDocument()
  const table = screen.getByRole('table', { name: 'Rate Limits per API' })
  for (const column of ['Platform', 'API', 'Used', 'Cap', 'Reserve', 'Resets at']) {
    expect(within(table).getByRole('columnheader', { name: column })).toBeInTheDocument()
  }
})

test('draws each Rate Limit\'s use as a bar that turns amber once runs reach the reserve', async () => {
  render(<RateLimitsPage />)

  const dataApi = await screen.findByRole('row', { name: /YouTube Data API/ })
  const gauge = within(dataApi).getByRole('meter', { name: 'YouTube Data API: 1,234 of 10,000 used' })
  expect(gauge).toHaveAttribute('value', '1234')
  expect(gauge).toHaveAttribute('max', '10000')
  expect(gauge).toHaveAttribute('high', '9000')
})

test('shows an API it has no name for by its key', async () => {
  vi.stubGlobal('fetch', vi.fn(async (url: string) => json(url === '/api/rate-limits' ? [{
    platform: 'youtube', platformName: 'YouTube', api: 'reporting-api', used: 1, cap: 10, reserve: 1,
    resetsAt: '2026-01-01T08:00:00Z',
  }] : [])))

  render(<RateLimitsPage />)

  expect(await screen.findByRole('row', { name: /YouTube reporting-api/ })).toBeInTheDocument()
})

test('shows each Platform switch with its state', async () => {
  render(<RateLimitsPage />)

  expect(screen.getByRole('heading', { name: 'Platform switches' })).toBeInTheDocument()
  const publicPages = await screen.findByRole('row', { name: /facebook.public-pages-enabled/ })
  expect(within(publicPages).getByText('Facebook')).toBeInTheDocument()
  expect(within(publicPages).getByText('Off')).toBeInTheDocument()
  expect(within(publicPages).getByText(/Pages we don't own can be added/)).toBeInTheDocument()
})

test('says so when the Rate Limits cannot be read', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ status: 500, detail: 'Something went wrong' }, 500)))

  render(<RateLimitsPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
})
