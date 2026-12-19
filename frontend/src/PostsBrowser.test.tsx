import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import PostsBrowser from './PostsBrowser.tsx'
import { fireEvent, present, render, screen, within } from './ui/testing.ts'

const POSTGAME_SHOW = {
  id: 11, platformPostId: 'Lw3pQmZ7cFo', publishedAt: '2025-12-28T02:15:00Z',
  permalink: 'https://www.youtube.com/watch?v=Lw3pQmZ7cFo', title: 'NBA Christmas Day Postgame Show',
  postType: 'LIVE', nativeType: 'youtube#video', state: 'FROZEN', handleId: 7, handleName: '@NBA',
  brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube', metricSnapshots: 2,
  latestMetrics: { label: 'PUBLIC', views: 90000, likes: null, comments: 512, shares: null },
}
const POSTGAME_SHOW_DETAIL = {
  ...POSTGAME_SHOW,
  metricSnapshots: [
    { observedAt: '2026-01-01T00:00:00Z', label: 'PUBLIC', views: 88412, likes: null, comments: 500 },
    { observedAt: '2026-01-01T06:00:00Z', label: 'PUBLIC', views: 90000, likes: null, comments: 512 },
  ],
}
const RAW_PAYLOAD = {
  id: 5, label: 'PUBLIC', endpoint: 'videos.list', apiVersion: 'v3', fetchedAt: '2026-01-01T06:00:00Z',
  content: { kind: 'youtube#video', id: 'Lw3pQmZ7cFo' },
}

let requested: string[]

const REVERSED_RANGE_DETAIL = 'publishedFrom (2025-12-31) must be on or before publishedTo (2025-12-01)'

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
}

function reversedRangeProblem() {
  return new Response(JSON.stringify({ status: 400, title: 'Bad Request', detail: REVERSED_RANGE_DETAIL }),
    { status: 400, headers: { 'Content-Type': 'application/problem+json' } })
}

beforeEach(() => {
  requested = []
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    requested.push(url)
    if (url === '/api/brands') return json([{ id: 1, name: 'NBA', platforms: [] }, { id: 2, name: 'WNBA', platforms: [] }])
    if (url === '/api/platforms') return json([{ key: 'youtube', name: 'YouTube', enabled: true }])
    if (url === '/api/posts/11') return json(POSTGAME_SHOW_DETAIL)
    if (url === '/api/posts/11/raw-payload') return json(RAW_PAYLOAD)
    if (url.includes('publishedFrom=2025-12-31&publishedTo=2025-12-01')) return reversedRangeProblem()
    if (url.startsWith('/api/posts') || url.startsWith('/api/handles/7/posts')) return json([POSTGAME_SHOW])
    return new Response(null, { status: 404 })
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test("a Handle's Posts are filtered by Post Type, state and published dates, and sorted, with no free-text search", async () => {
  render(<PostsBrowser handleId="7" />)

  const row = present((await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })).closest('tr'))
  expect(within(row).getByText('Frozen')).toBeInTheDocument()
  expect(within(row).getByText('90000')).toBeInTheDocument()

  fireEvent.change(screen.getByLabelText('Post Type'), { target: { value: 'LIVE' } })
  fireEvent.change(screen.getByLabelText('State'), { target: { value: 'FROZEN' } })
  fireEvent.change(screen.getByLabelText('Published from'), { target: { value: '2025-12-01' } })
  fireEvent.change(screen.getByLabelText('Published to'), { target: { value: '2025-12-31' } })
  fireEvent.change(screen.getByLabelText('Sort'), { target: { value: 'MOST_VIEWS' } })

  await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })
  expect(requested).toContain(
    '/api/handles/7/posts?postType=LIVE&state=FROZEN&publishedFrom=2025-12-01&publishedTo=2025-12-31&sort=MOST_VIEWS')
  expect(screen.queryByLabelText('Brand')).not.toBeInTheDocument()
  expect(screen.queryByRole('searchbox')).not.toBeInTheDocument()
  expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
})

test('the Posts screen adds Brand and Platform filters and shows each Post\'s Handle', async () => {
  render(<PostsBrowser />)

  const row = present((await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })).closest('tr'))
  expect(within(row).getByText('@NBA')).toBeInTheDocument()
  expect(within(row).getByText('YouTube')).toBeInTheDocument()

  await screen.findByRole('option', { name: 'WNBA' })
  fireEvent.change(screen.getByLabelText('Brand'), { target: { value: '2' } })
  fireEvent.change(screen.getByLabelText('Platform'), { target: { value: 'youtube' } })

  await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })
  expect(requested).toContain('/api/posts?brandId=2&platform=youtube')
})

test('clicking a Post opens its side panel with its type, state, link, chart and Metric Snapshot table', async () => {
  render(<PostsBrowser handleId="7" />)

  fireEvent.click(await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' }))

  const panel = await screen.findByRole('complementary', { name: 'NBA Christmas Day Postgame Show' })
  expect(within(panel).getByText('live (youtube#video)')).toBeInTheDocument()
  expect(within(panel).getByText('Frozen')).toBeInTheDocument()
  expect(within(panel).getByRole('link', { name: 'Open on YouTube' }))
    .toHaveAttribute('href', 'https://www.youtube.com/watch?v=Lw3pQmZ7cFo')
  expect(within(panel).getByRole('img', { name: /Views over time/ })).toBeInTheDocument()

  const table = within(panel).getByRole('table', { name: 'Metric Snapshots' })
  const rows = within(table).getAllByRole('row')
  expect(rows).toHaveLength(3)
  expect(within(rows[1]).getByText('Public')).toBeInTheDocument()
  expect(within(rows[1]).getByText('88412')).toBeInTheDocument()
  expect(within(rows[1]).getAllByText('—').length).toBeGreaterThan(0)
  expect(within(panel).queryByRole('region', { name: 'Latest Raw Payload' })).not.toBeInTheDocument()
  expect(requested).not.toContain('/api/posts/11/raw-payload')

  fireEvent.click(within(panel).getByRole('button', { name: 'Close' }))
  expect(screen.queryByRole('complementary')).not.toBeInTheDocument()
})

test('an Admin also sees the latest Raw Payload in the side panel', async () => {
  render(<PostsBrowser handleId="7" canSeeRawPayloads />)

  fireEvent.click(await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' }))

  const panel = await screen.findByRole('complementary', { name: 'NBA Christmas Day Postgame Show' })
  const raw = await within(panel).findByRole('region', { name: 'Latest Raw Payload' })
  expect(within(raw).getByText(/videos\.list v3/)).toBeInTheDocument()
  expect(within(raw).getByText(/"kind": "youtube#video"/)).toBeInTheDocument()
})

test.each([
  ['the Posts screen', undefined],
  ["a Handle's Posts tab", '7'],
])('on %s a reversed published range shows the server\'s detail and no Posts, until the range is fixed',
  async (_, handleId) => {
    render(<PostsBrowser handleId={handleId} />)
    await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })

    fireEvent.change(screen.getByLabelText('Published from'), { target: { value: '2025-12-31' } })
    fireEvent.change(screen.getByLabelText('Published to'), { target: { value: '2025-12-01' } })

    expect(await screen.findByRole('alert')).toHaveTextContent(REVERSED_RANGE_DETAIL)
    expect(screen.queryByRole('button', { name: 'NBA Christmas Day Postgame Show' })).not.toBeInTheDocument()
    expect(screen.queryByText('No Posts match.')).not.toBeInTheDocument()

    fireEvent.change(screen.getByLabelText('Published to'), { target: { value: '2025-12-31' } })

    await screen.findByRole('button', { name: 'NBA Christmas Day Postgame Show' })
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

test('each published date picker offers only dates on the right side of the other', () => {
  render(<PostsBrowser handleId="7" />)
  const from = screen.getByLabelText('Published from')
  const to = screen.getByLabelText('Published to')
  expect(from).not.toHaveAttribute('max')
  expect(to).not.toHaveAttribute('min')

  fireEvent.change(from, { target: { value: '2025-12-01' } })
  fireEvent.change(to, { target: { value: '2025-12-31' } })

  expect(screen.getByLabelText('Published to')).toHaveAttribute('min', '2025-12-01')
  expect(screen.getByLabelText('Published from')).toHaveAttribute('max', '2025-12-31')
})
