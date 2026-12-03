import { render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import RateLimitsPage from './RateLimitsPage.jsx'

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn(async (url) => (url === '/api/rate-limits'
    ? json([
      {
        platform: 'youtube', platformName: 'YouTube', bucket: 'data-api', used: 1234, cap: 10000, reserve: 1000,
        resetsAt: '2026-01-01T08:00:00Z',
      },
      {
        platform: 'youtube', platformName: 'YouTube', bucket: 'analytics-api', used: 12, cap: 5000, reserve: 500,
        resetsAt: '2026-01-01T08:00:00Z',
      },
    ])
    : json({ status: 404 }, 404))))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('shows used, cap and reserve per Platform and quota bucket', async () => {
  render(<RateLimitsPage />)

  expect(screen.getByRole('heading', { name: 'Rate Limits' })).toBeInTheDocument()
  const dataApi = await screen.findByRole('row', { name: /YouTube data-api/ })
  expect(within(dataApi).getByText('1,234')).toBeInTheDocument()
  expect(within(dataApi).getByText('10,000')).toBeInTheDocument()
  expect(within(dataApi).getByText('1,000')).toBeInTheDocument()
  const analyticsApi = screen.getByRole('row', { name: /YouTube analytics-api/ })
  expect(within(analyticsApi).getByText('12')).toBeInTheDocument()
  expect(within(analyticsApi).getByText('5,000')).toBeInTheDocument()
  for (const column of ['Platform', 'Quota bucket', 'Used', 'Cap', 'Reserve', 'Resets at']) {
    expect(screen.getByRole('columnheader', { name: column })).toBeInTheDocument()
  }
})

test('says so when the Rate Limits cannot be read', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ status: 500, detail: 'Something went wrong' }, 500)))

  render(<RateLimitsPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
})
