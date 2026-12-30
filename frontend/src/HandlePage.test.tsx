import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import { forgetCsrfToken } from './api.ts'
import HandlePage from './HandlePage.tsx'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}
const COMPLETED_RUN = {
  id: 3, handleId: 7, kind: 'MANUAL', status: 'COMPLETED', trackingWindowDays: 14, cost: 4, postsCollected: 3,
  followers: 23400000, postCount: 61234, startedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-01T00:00:01Z',
}
const QUEUED_RUN = {
  id: 4, handleId: 7, kind: 'MANUAL', status: 'QUEUED', trackingWindowDays: 100, overrideDays: 100, cost: null,
  postsCollected: null, followers: null, postCount: null, startedAt: null, endedAt: null,
  dueAt: '2026-01-01T00:00:00Z',
}
const ESTIMATE = {
  platform: 'youtube', platformName: 'YouTube', handles: 1, expectedCost: 29, handlesWithoutEstimate: 0,
  remainingReserve: 1000, remainingForManualRuns: 9996,
}
const LIVE_POST = {
  id: 11, platformPostId: 'Lw3pQmZ7cFo', publishedAt: '2025-12-28T02:15:00Z',
  permalink: 'https://www.youtube.com/watch?v=Lw3pQmZ7cFo', title: 'NBA Christmas Day Postgame Show',
  postType: 'LIVE', nativeType: 'youtube#video', durationSeconds: 3723, metricSnapshots: 1,
  latestMetrics: { label: 'PUBLIC', views: 88412, likes: null, comments: 512, shares: null },
}

interface Request {
  method: string
  url: string
  body?: unknown
}

let runs: object[]
let requests: Request[]
let handleStatus: string

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function fakeServer() {
  return vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url.startsWith('/api/manual-runs/estimate?')) {
        requests.push({ method, url })
        return json([ESTIMATE])
      }
      if (url === '/api/handles/7') return json({ ...NBA_HANDLE, status: handleStatus })
      if (url === '/api/handles/7/runs') return json(runs)
      if (url === '/api/handles/7/posts') return json(runs.length ? [LIVE_POST] : [])
    }
    requests.push({ method, url, body: options.body && JSON.parse(options.body as string) })
    if (method === 'POST' && url === '/api/manual-runs') {
      runs = [QUEUED_RUN, COMPLETED_RUN]
      return json([QUEUED_RUN], 202)
    }
    if (method === 'POST' && url === '/api/handles/7/restart') {
      handleStatus = 'ACTIVE'
      return json({ ...NBA_HANDLE, status: handleStatus })
    }
    return new Response(null, { status: 404 })
  })
}

beforeEach(() => {
  forgetCsrfToken()
  runs = []
  requests = []
  handleStatus = 'ACTIVE'
  vi.stubGlobal('fetch', fakeServer())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('the Runs tab lists each run with its cost and what it collected', async () => {
  runs = [COMPLETED_RUN]
  render(<HandlePage handleId="7" canStartRuns={false} />)

  const runsTab = await screen.findByRole('tabpanel', { name: 'Runs' })
  const row = present((await within(runsTab).findByText('Completed')).closest('tr'))
  expect(within(row).getByText('Manual')).toBeInTheDocument()
  expect(within(row).getByText('14 days')).toBeInTheDocument()
  expect(within(row).getByText('4')).toBeInTheDocument()
  expect(within(row).getByText('3 Posts, 23400000 followers')).toBeInTheDocument()
})

test('an Operator sees the expected cost, then queues a Manual Run with a Tracking Window Override', async () => {
  render(<HandlePage handleId="7" canStartRuns />)

  fireEvent.click(await screen.findByRole('button', { name: 'Start Manual Run' }))
  const form = await screen.findByRole('form', { name: 'Start Manual Run' })
  fireEvent.change(within(form).getByLabelText('Tracking Window Override in days (optional)'),
    { target: { value: '100' } })
  expect(await within(form).findByText(/expected cost 29 units\. Reserve left: 1,000 units; Manual Runs may use 9,996/))
    .toBeInTheDocument()
  fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))

  expect(await screen.findByRole('status')).toHaveTextContent('Queued 1 Collection Run, ahead of scheduled runs.')
  const runsTab = screen.getByRole('tabpanel', { name: 'Runs' })
  const row = present((await within(runsTab).findByText('Queued')).closest('tr'))
  expect(within(row).getByText('100 days (Override)')).toBeInTheDocument()
  expect(requests).toContainEqual({ method: 'GET', url: '/api/manual-runs/estimate?handleId=7&overrideDays=100' })
  expect(requests).toContainEqual(
    { method: 'POST', url: '/api/manual-runs', body: { handleId: 7, overrideDays: 100 } })
})

test('the Posts tab shows each Post with its latest metrics and a dash for a value not given', async () => {
  runs = [COMPLETED_RUN]
  render(<HandlePage handleId="7" canStartRuns={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Posts' }))

  const postsTab = await screen.findByRole('tabpanel', { name: 'Posts' })
  const opener = await within(postsTab).findByRole('button', { name: 'NBA Christmas Day Postgame Show' })
  const row = present(opener.closest('tr'))
  expect(within(row).getByText('live')).toBeInTheDocument()
  expect(within(row).getByText('88412')).toBeInTheDocument()
  expect(within(row).getAllByText('—').length).toBeGreaterThan(0)
})

test('a Viewer sees no Start Manual Run button', async () => {
  render(<HandlePage handleId="7" canStartRuns={false} />)

  expect(await screen.findByRole('heading', { name: '@NBA' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Start Manual Run' })).not.toBeInTheDocument()
})

test('a Stopped Handle says so, and an Operator restarts it before starting a Manual Run', async () => {
  handleStatus = 'STOPPED'
  render(<HandlePage handleId="7" canStartRuns />)

  const note = await screen.findByRole('note')
  expect(within(note).getByText('Stopped')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Start Manual Run' })).not.toBeInTheDocument()
  fireEvent.click(within(note).getByRole('button', { name: 'Restart Handle' }))

  expect(await screen.findByRole('button', { name: 'Start Manual Run' })).toBeInTheDocument()
  expect(screen.queryByRole('note')).not.toBeInTheDocument()
  expect(requests).toEqual([{ method: 'POST', url: '/api/handles/7/restart' }])
})

test('a Viewer sees a Stopped Handle but cannot restart it', async () => {
  handleStatus = 'STOPPED'
  render(<HandlePage handleId="7" canStartRuns={false} />)

  const note = await screen.findByRole('note')
  expect(within(note).getByText('Stopped')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Restart Handle' })).not.toBeInTheDocument()
})

test('the Posts tab marks an Unavailable Post', async () => {
  runs = [COMPLETED_RUN]
  const unavailable = { ...LIVE_POST, unavailableAt: '2026-01-01T06:00:00Z' }
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/handles/7/posts') return json([unavailable])
    if (url === '/api/handles/7/runs') return json(runs)
    return json(NBA_HANDLE)
  }))
  render(<HandlePage handleId="7" canStartRuns={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Posts' }))

  const postsTab = await screen.findByRole('tabpanel', { name: 'Posts' })
  expect(await within(postsTab).findByText(/^Unavailable since/)).toBeInTheDocument()
})

describe('when another Handle opens in place on the Schedule tab', () => {
  const NBA_SCHEDULE = {
    times: ['09:00'], dayRule: 'EVERY_DAY', weekdays: null, monthDays: null, everyDays: null, startDate: null,
    trackingWindowDays: 14, nextRunAt: null, longestGapHours: 24, gapLongerThanTrackingWindow: false, pushedTimes: [],
  }
  const OTHER_SCHEDULE = { ...NBA_SCHEDULE, times: ['18:00'] }
  const NBA_LOAD = 'GET /api/handles/7/schedule'
  const NBA_SAVE = 'PUT /api/handles/7/schedule'
  const OTHER_LOAD = 'GET /api/handles/8/schedule'

  let pending: Map<string, (response: Response) => void>

  beforeEach(() => {
    pending = new Map()
    vi.stubGlobal('fetch', vi.fn((url: string, options: RequestInit = {}) => {
      if (url.endsWith('/schedule')) {
        return new Promise<Response>((resolve) => { pending.set(`${options.method ?? 'GET'} ${url}`, resolve) })
      }
      if (url === '/api/csrf') return Promise.resolve(json(CSRF))
      return Promise.resolve(json(url.endsWith('/runs') ? [] : NBA_HANDLE))
    }))
  })

  function letLateAnswersArrive() {
    return new Promise((resolve) => setTimeout(resolve, 0))
  }

  async function answer(request: string, response: Response) {
    await waitFor(() => expect([...pending.keys()]).toContain(request))
    present(pending.get(request))(response)
    await letLateAnswersArrive()
  }

  function openNbaSchedule() {
    const { rerender } = render(<HandlePage handleId="7" canChangeSchedule />)
    fireEvent.click(screen.getByRole('tab', { name: 'Schedule' }))
    return { openOtherHandle: () => rerender(<HandlePage handleId="8" canChangeSchedule />) }
  }

  function expectOnlyTheOtherTimes() {
    expect(screen.getByText('18:00')).toBeInTheDocument()
    expect(screen.queryByText('09:00')).not.toBeInTheDocument()
  }

  test("a late answer to the previous Handle's load is not shown", async () => {
    const { openOtherHandle } = openNbaSchedule()
    openOtherHandle()

    await answer(OTHER_LOAD, json(OTHER_SCHEDULE))
    await answer(NBA_LOAD, json(NBA_SCHEDULE))

    expectOnlyTheOtherTimes()
  })

  test("a late answer to the previous Handle's save is not shown", async () => {
    const { openOtherHandle } = openNbaSchedule()
    await answer(NBA_LOAD, json(NBA_SCHEDULE))
    fireEvent.click(screen.getByRole('button', { name: 'Save schedule' }))
    await waitFor(() => expect([...pending.keys()]).toContain(NBA_SAVE))
    openOtherHandle()

    await answer(OTHER_LOAD, json(OTHER_SCHEDULE))
    await answer(NBA_SAVE, json(NBA_SCHEDULE))

    expectOnlyTheOtherTimes()
  })

  test("a late failure of the previous Handle's load shows no error", async () => {
    const { openOtherHandle } = openNbaSchedule()
    openOtherHandle()

    await answer(OTHER_LOAD, json(OTHER_SCHEDULE))
    await answer(NBA_LOAD, json({ status: 503, detail: 'Schedule not loaded' }, 503))

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expectOnlyTheOtherTimes()
  })

  test("the previous Handle's times are gone while the new Handle's schedule loads, and a failed load shows its error", async () => {
    const { openOtherHandle } = openNbaSchedule()
    await answer(NBA_LOAD, json(NBA_SCHEDULE))
    openOtherHandle()

    expect(screen.queryByText('09:00')).not.toBeInTheDocument()
    await answer(OTHER_LOAD, json({ status: 503, detail: 'Schedule not loaded' }, 503))

    expect(screen.getByRole('alert')).toHaveTextContent('Schedule not loaded')
  })
})
