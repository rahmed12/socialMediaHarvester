import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import DeletionLogPage from './DeletionLogPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, render, screen, waitFor, within } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const PURGES = {
  lastPurge: {
    scheduledFor: '2026-02-01T03:00:00Z', status: 'SUCCEEDED', startedAt: '2026-02-01T03:00:10Z',
    endedAt: '2026-02-01T03:01:00Z', failure: null,
  },
  nextPurgeAt: '2026-02-02T03:00:00Z',
  recentRuns: [
    {
      scheduledFor: '2026-02-01T03:00:00Z', status: 'SUCCEEDED', startedAt: '2026-02-01T03:00:10Z',
      endedAt: '2026-02-01T03:01:00Z', failure: null,
    },
    { scheduledFor: '2026-01-31T03:00:00Z', status: 'MISSED', startedAt: null, endedAt: null, failure: null },
    {
      scheduledFor: '2026-01-30T03:00:00Z', status: 'FAILED', startedAt: '2026-01-30T03:00:00Z',
      endedAt: '2026-01-30T03:00:01Z', failure: 'IllegalStateException',
    },
  ],
}

const LOG = [{
  id: 7, platform: 'youtube', platformName: 'YouTube', scope: 'PLAIN_HANDLES', reason: 'PLAIN_HANDLE_AGE',
  requestedAt: '2026-02-01T03:00:10Z', completedAt: '2026-02-01T03:00:40Z', rawPayloads: 1234, posts: 3,
  metricSnapshots: 45, handleSnapshots: 1, confirmationCode: null,
}, {
  id: 8, platform: 'instagram', platformName: 'Instagram', scope: 'PERSONS_AUTHORIZATIONS',
  reason: 'DATA_DELETION_REQUEST', requestedAt: '2026-02-01T01:00:00Z', completedAt: '2026-02-01T03:00:20Z',
  rawPayloads: 4, posts: 0, metricSnapshots: 4, handleSnapshots: 0, confirmationCode: 'Q2hhbmdlZEJ5TWV0YQ',
}]

const PLATFORMS = [
  { key: 'instagram', name: 'Instagram', enabled: true },
  { key: 'youtube', name: 'YouTube', enabled: false },
]

let requests: { url: string; body: unknown }[]
let pending: { platform: string; platformName: string; requestedAt: string }[]

beforeEach(() => {
  forgetCsrfToken()
  requests = []
  pending = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' })
    if (method === 'POST' && url === '/api/platforms/youtube/purges') {
      requests.push({ url, body: JSON.parse(String(options.body)) })
      const request = { platform: 'youtube', platformName: 'YouTube', requestedAt: '2026-02-01T10:00:00Z' }
      pending = [request]
      return json(request, 202)
    }
    if (url === '/api/purges') return json({ ...PURGES, pendingPlatformPurges: pending })
    if (url === '/api/deletion-log') return json(LOG)
    if (url === '/api/platforms') return json(PLATFORMS)
    return json({ status: 404 }, 404)
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('shows the last and next purge and each recent due time', async () => {
  render(<DeletionLogPage />)

  expect(screen.getByRole('heading', { name: 'Deletion Log & purge' })).toBeInTheDocument()
  expect(await screen.findByText('Last purge:', { exact: false })).toHaveTextContent('Succeeded')
  expect(screen.getByText('Next purge:', { exact: false })).toHaveTextContent(
    new Date('2026-02-02T03:00:00Z').toLocaleString())
  const runs = screen.getByRole('table', { name: 'Recent purges' })
  expect(within(runs).getByRole('row', { name: /Missed/ })).toBeInTheDocument()
  expect(within(runs).getByRole('row', { name: /Failed/ })).toHaveTextContent('IllegalStateException')
})

test('lists the Deletion Log with scope, reason and row counts', async () => {
  render(<DeletionLogPage />)

  const log = await screen.findByRole('table', { name: 'Deletion Log' })
  const row = await within(log).findByRole('row', { name: /YouTube/ })
  expect(row).toHaveTextContent('Plain Handles')
  expect(row).toHaveTextContent('Plain Handle cap')
  expect(within(row).getByText('1,234')).toBeInTheDocument()
  expect(within(row).getByText('45')).toBeInTheDocument()
  for (const column of ['Platform', 'Scope', 'Reason', 'Requested', 'Completed', 'Raw Payloads', 'Posts',
    'Metric Snapshots', 'Handle Snapshots', 'Confirmation code']) {
    expect(within(log).getByRole('columnheader', { name: column })).toBeInTheDocument()
  }
})

test('a Meta Data Deletion Request\'s entry shows its confirmation code', async () => {
  render(<DeletionLogPage />)

  const log = await screen.findByRole('table', { name: 'Deletion Log' })
  const row = await within(log).findByRole('row', { name: /Instagram/ })
  expect(row).toHaveTextContent('One person\'s Authorizations')
  expect(row).toHaveTextContent('Meta Data Deletion Request')
  expect(row).toHaveTextContent('Q2hhbmdlZEJ5TWV0YQ')
})

test('a whole-Platform purge is asked for only once the Platform\'s name is typed', async () => {
  render(<DeletionLogPage />)

  const form = await screen.findByRole('form', { name: 'Purge a whole Platform' })
  const platform = within(form).getByLabelText('Platform')
  await within(form).findByRole('option', { name: 'YouTube' })
  fireEvent.change(platform, { target: { value: 'youtube' } })
  const confirmation = within(form).getByLabelText('Type the Platform\'s name to confirm')
  const button = within(form).getByRole('button', { name: 'Request whole-Platform purge' })
  expect(button).toBeDisabled()
  fireEvent.change(confirmation, { target: { value: 'youtube' } })
  expect(button).toBeDisabled()
  fireEvent.change(confirmation, { target: { value: 'YouTube' } })
  fireEvent.click(button)

  const waiting = await screen.findByRole('list', { name: 'Waiting for the next purge' })
  expect(within(waiting).getByText('YouTube', { exact: false })).toBeInTheDocument()
  expect(requests).toEqual([{ url: '/api/platforms/youtube/purges', body: { confirmation: 'YouTube' } }])
  await waitFor(() => expect(confirmation).toHaveValue(''))
})

test('lists the whole-Platform purges waiting for the next purge', async () => {
  pending = [{ platform: 'instagram', platformName: 'Instagram', requestedAt: '2026-02-01T10:00:00Z' }]

  render(<DeletionLogPage />)

  const waiting = await screen.findByRole('list', { name: 'Waiting for the next purge' })
  expect(within(waiting).getByText('Instagram', { exact: false })).toHaveTextContent(
    new Date('2026-02-01T10:00:00Z').toLocaleString())
})

test('says so when the purges cannot be read', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ status: 500, detail: 'Something went wrong' }, 500)))

  render(<DeletionLogPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
})
