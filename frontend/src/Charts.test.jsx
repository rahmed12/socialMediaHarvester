import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import HandlePage from './HandlePage.jsx'
import BrandPage from './BrandPage.jsx'
import { forgetCsrfToken } from './api.js'

const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}
const HANDLE_CHARTS = {
  metrics: [
    { day: '2026-01-01', views: 2251616, likes: 55231, comments: 3802, shares: null, saves: null, reach: null,
      watchTimeSeconds: null },
    { day: '2026-01-02', views: 2328612, likes: 55231, comments: 3802, shares: null, saves: null, reach: null,
      watchTimeSeconds: null },
  ],
  followers: [
    { observedAt: '2026-01-01T00:00:00Z', followers: 23400000, postCount: 61234 },
    { observedAt: '2026-01-05T09:00:00Z', followers: 23500000, postCount: 61240 },
  ],
}
const BRAND_CHARTS = [
  {
    platformKey: 'youtube', platformName: 'YouTube', days: ['2026-01-01', '2026-01-02'],
    handles: [
      { handleId: 7, name: '@NBA', views: [2251616, 2328612], likes: [55231, 55231], comments: [3802, 3802] },
      { handleId: 8, name: '@NBATV', views: [null, 1000], likes: [null, 10], comments: [null, 2] },
    ],
  },
]

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const ANSWERS = {
  '/api/handles/7': NBA_HANDLE,
  '/api/handles/7/runs': [],
  '/api/handles/7/posts': [],
  '/api/handles/7/charts': HANDLE_CHARTS,
  '/api/brands/1': { id: 1, name: 'NBA' },
  '/api/brands/1/handles': [],
  '/api/brands/1/charts': BRAND_CHARTS,
}

beforeEach(() => {
  forgetCsrfToken()
  vi.stubGlobal('fetch', vi.fn(async (url) => (url in ANSWERS ? json(ANSWERS[url]) : new Response(null, { status: 404 }))))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('the Handle Charts tab has a chart per metric given, and the follower chart, with no growth figures', async () => {
  render(<HandlePage handleId="7" canStartRuns={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Charts' }))

  const chartsTab = await screen.findByRole('tabpanel', { name: 'Charts' })
  const views = await within(chartsTab).findByRole('figure', { name: 'Views' })
  expect(within(views).getByRole('img', { name: 'Views chart' })).toBeInTheDocument()
  expect(within(views).getByRole('row', { name: '2026-01-02 2328612' })).toBeInTheDocument()
  expect(within(chartsTab).getByRole('figure', { name: 'Likes' })).toBeInTheDocument()
  expect(within(chartsTab).getByRole('figure', { name: 'Comments' })).toBeInTheDocument()
  // YouTube's Public Data gives no shares: no chart of zeros for them.
  expect(within(chartsTab).queryByRole('figure', { name: 'Shares' })).not.toBeInTheDocument()
  const followers = within(chartsTab).getByRole('figure', { name: 'Followers' })
  expect(within(followers).getByRole('row', { name: '2026-01-05T09:00:00Z 23500000' })).toBeInTheDocument()
  expect(chartsTab).not.toHaveTextContent(/growth|change|%/i)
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
})
