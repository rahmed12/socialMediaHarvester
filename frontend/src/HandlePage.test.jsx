import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import HandlePage from './HandlePage.jsx'
import { forgetCsrfToken } from './api.js'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const NBA_HANDLE = {
  id: 7, brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  platformAccountId: 'UCWJ2lWNubArHWmf3FIHbfcQ', name: '@NBA', status: 'ACTIVE',
}
const COMPLETED_RUN = {
  id: 3, handleId: 7, kind: 'MANUAL', status: 'COMPLETED', trackingWindowDays: 14, cost: 4, postsCollected: 3,
  followers: 23400000, postCount: 61234, startedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-01T00:00:01Z',
}
const LIVE_POST = {
  id: 11, platformPostId: 'Lw3pQmZ7cFo', publishedAt: '2025-12-28T02:15:00Z',
  permalink: 'https://www.youtube.com/watch?v=Lw3pQmZ7cFo', title: 'NBA Christmas Day Postgame Show',
  postType: 'LIVE', nativeType: 'youtube#video', durationSeconds: 3723, metricSnapshots: 1,
  latestMetrics: { label: 'PUBLIC', views: 88412, likes: null, comments: 512, shares: null },
}

let runs
let requests
let handleStatus

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function fakeServer() {
  return vi.fn(async (url, options = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json(CSRF)
    if (method === 'GET') {
      if (url === '/api/handles/7') return json({ ...NBA_HANDLE, status: handleStatus })
      if (url === '/api/handles/7/runs') return json(runs)
      if (url === '/api/handles/7/posts') return json(runs.length ? [LIVE_POST] : [])
    }
    requests.push({ method, url })
    if (method === 'POST' && url === '/api/handles/7/runs') {
      runs = [COMPLETED_RUN]
      return json(COMPLETED_RUN, 201)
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

test('an Operator starts a Manual Run and the Runs tab lists it with its cost and what it collected', async () => {
  render(<HandlePage handleId="7" canStartRuns />)

  expect(await screen.findByRole('heading', { name: '@NBA' })).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run' }))

  const runsTab = await screen.findByRole('tabpanel', { name: 'Runs' })
  const row = (await within(runsTab).findByText('Completed')).closest('tr')
  expect(within(row).getByText('Manual')).toBeInTheDocument()
  expect(within(row).getByText('4')).toBeInTheDocument()
  expect(within(row).getByText('3 Posts, 23400000 followers')).toBeInTheDocument()
  expect(requests).toEqual([{ method: 'POST', url: '/api/handles/7/runs' }])
})

test('the Posts tab shows each Post with its latest metrics and a dash for a value not given', async () => {
  runs = [COMPLETED_RUN]
  render(<HandlePage handleId="7" canStartRuns={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Posts' }))

  const postsTab = await screen.findByRole('tabpanel', { name: 'Posts' })
  const link = await within(postsTab).findByRole('link', { name: 'NBA Christmas Day Postgame Show' })
  expect(link).toHaveAttribute('href', 'https://www.youtube.com/watch?v=Lw3pQmZ7cFo')
  const row = link.closest('tr')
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
  vi.stubGlobal('fetch', vi.fn(async (url) => {
    if (url === '/api/handles/7/posts') return json([unavailable])
    if (url === '/api/handles/7/runs') return json(runs)
    return json(NBA_HANDLE)
  }))
  render(<HandlePage handleId="7" canStartRuns={false} />)

  fireEvent.click(await screen.findByRole('tab', { name: 'Posts' }))

  const postsTab = await screen.findByRole('tabpanel', { name: 'Posts' })
  expect(await within(postsTab).findByText(/^Unavailable since/)).toBeInTheDocument()
})
