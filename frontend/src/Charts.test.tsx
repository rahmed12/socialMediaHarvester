import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import { BrandCharts } from './Charts.tsx'
import HandlePage from './HandlePage.tsx'
import { fireEvent, render, screen, within } from './ui/testing.ts'

const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}
const PUBLIC_ONLY = {
  views: 'PUBLIC', likes: 'PUBLIC', comments: 'PUBLIC', shares: null, saves: null, reach: null,
  watchTimeSeconds: null,
}
// The Handle became an Authorized Handle on the second day: Private Data from then on.
const AUTHORIZED_HANDLE_CHARTS = {
  metrics: [
    { day: '2026-01-01', views: 2251616, likes: 55231, comments: 3802, shares: null, saves: null, reach: null,
      watchTimeSeconds: null, sources: PUBLIC_ONLY },
    { day: '2026-01-02', views: 2260895, likes: 57594, comments: 3819, shares: 7715, saves: null, reach: null,
      watchTimeSeconds: 496285080,
      sources: {
        views: 'PRIVATE', likes: 'PRIVATE', comments: 'PRIVATE', shares: 'PRIVATE', saves: null, reach: null,
        watchTimeSeconds: 'PRIVATE',
      } },
  ],
  followers: [],
}
const HANDLE_CHARTS = {
  metrics: [
    { day: '2026-01-01', views: 2251616, likes: 55231, comments: 3802, shares: null, saves: null, reach: null,
      watchTimeSeconds: null, sources: PUBLIC_ONLY },
    { day: '2026-01-02', views: 2328612, likes: 55231, comments: 3802, shares: null, saves: null, reach: null,
      watchTimeSeconds: null, sources: PUBLIC_ONLY },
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

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const ANSWERS: Record<string, unknown> = {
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
  vi.stubGlobal('fetch', vi.fn(async (url: string) => (url in ANSWERS ? json(ANSWERS[url]) : new Response(null, { status: 404 }))))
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
  expect(within(views).getByRole('row', { name: '2026-01-02 2328612 Public' })).toBeInTheDocument()
  expect(within(chartsTab).getByRole('figure', { name: 'Likes' })).toBeInTheDocument()
  expect(within(chartsTab).getByRole('figure', { name: 'Comments' })).toBeInTheDocument()
  // YouTube's Public Data gives no shares: no chart of zeros for them.
  expect(within(chartsTab).queryByRole('figure', { name: 'Shares' })).not.toBeInTheDocument()
  const followers = within(chartsTab).getByRole('figure', { name: 'Followers' })
  expect(within(followers).getByRole('row', { name: '2026-01-05T09:00:00Z 23500000' })).toBeInTheDocument()
  expect(chartsTab).not.toHaveTextContent(/growth|change|%/i)
})

test('a Brand chart stacks the Handles of each Platform for the picked metric', async () => {
  // The same Brand charts the Brand page's Charts tab shows (that test moves here with BrandPage at the cutover).
  render(<section role="tabpanel" aria-label="Charts"><BrandCharts brandId="1" /></section>)

  const chartsTab = screen.getByRole('tabpanel', { name: 'Charts' })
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

test('a Handle chart takes Private Data where given and marks the day its source switches', async () => {
  ANSWERS['/api/handles/7/charts'] = AUTHORIZED_HANDLE_CHARTS
  try {
    render(<HandlePage handleId="7" canStartRuns={false} />)

    fireEvent.click(await screen.findByRole('tab', { name: 'Charts' }))

    const chartsTab = await screen.findByRole('tabpanel', { name: 'Charts' })
    const views = await within(chartsTab).findByRole('figure', { name: 'Views' })
    expect(within(views).getByRole('row', { name: '2026-01-01 2251616 Public' })).toBeInTheDocument()
    expect(within(views).getByRole('row', { name: '2026-01-02 2260895 Private' })).toBeInTheDocument()
    expect(within(views).getByRole('list', { name: 'Views source switches' }))
      .toHaveTextContent('Views: Private Data from 2026-01-02')
    expect(within(views).getByRole('img', { name: 'Views chart' }).querySelector('line[stroke-dasharray]'))
      .not.toBeNull()
    // Only Private Data gives watch time: its chart starts Private, with nothing to switch from.
    const watchTime = within(chartsTab).getByRole('figure', { name: 'Watch time (seconds)' })
    expect(within(watchTime).getByRole('row', { name: '2026-01-02 496285080 Private' })).toBeInTheDocument()
    expect(within(watchTime).queryByRole('list')).not.toBeInTheDocument()
  }
  finally {
    ANSWERS['/api/handles/7/charts'] = HANDLE_CHARTS
  }
})
