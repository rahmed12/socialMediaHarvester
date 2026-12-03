import { render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import DeletionLogPage from './DeletionLogPage.jsx'

function json(body, status = 200) {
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
}]

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn(async (url) => {
    if (url === '/api/purges') return json(PURGES)
    if (url === '/api/deletion-log') return json(LOG)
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
    'Metric Snapshots', 'Handle Snapshots']) {
    expect(within(log).getByRole('columnheader', { name: column })).toBeInTheDocument()
  }
})

test('says so when the purges cannot be read', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ status: 500, detail: 'Something went wrong' }, 500)))

  render(<DeletionLogPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
})
