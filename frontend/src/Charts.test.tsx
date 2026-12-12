import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import { BrandCharts } from './Charts.tsx'
import { fireEvent, render, screen, within } from './ui/testing.ts'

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
  '/api/brands/1/charts': BRAND_CHARTS,
}

beforeEach(() => {
  forgetCsrfToken()
  vi.stubGlobal('fetch', vi.fn(async (url: string) => (url in ANSWERS ? json(ANSWERS[url]) : new Response(null, { status: 404 }))))
})

afterEach(() => {
  vi.unstubAllGlobals()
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
