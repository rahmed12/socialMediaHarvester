import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import CollectionRunsPage from './CollectionRunsPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { present, render, screen, within } from './ui/testing.ts'

const RUN = {
  id: 3, handleId: 7, handleName: '@NBA', brandId: 1, brandName: 'NBA', platform: 'youtube', platformName: 'YouTube',
  kind: 'MANUAL', status: 'COMPLETED', trackingWindowDays: 14, overrideDays: null, cost: 4, postsCollected: 3,
  dueAt: '2026-01-01T00:00:00Z', startedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-01T00:00:01Z',
}
const QUEUED = {
  ...RUN, id: 4, status: 'QUEUED', trackingWindowDays: 100, overrideDays: 100, cost: null, postsCollected: null,
  startedAt: null, endedAt: null,
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

beforeEach(() => {
  forgetCsrfToken()
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/collection-runs') return json({ queued: [QUEUED], recent: [RUN] })
    if (url === '/api/platforms') return json([{ key: 'youtube', name: 'YouTube', enabled: true }])
    return new Response(null, { status: 404 })
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('the screen shows the queue and the recent runs, each with its Handle, Brand and Platform', async () => {
  render(<CollectionRunsPage />)

  const queue = await screen.findByRole('table', { name: 'Queue' })
  const waiting = present(within(queue).getByText('Queued').closest('tr'))
  expect(within(waiting).getByRole('link', { name: '@NBA' })).toHaveAttribute('href', '/handles/7')
  expect(within(waiting).getByText('100 days (Override)')).toBeInTheDocument()
  const recent = screen.getByRole('table', { name: 'Recent runs' })
  const ended = present(within(recent).getByText('Completed').closest('tr'))
  expect(within(ended).getByRole('link', { name: 'NBA' })).toHaveAttribute('href', '/brands/1')
  expect(within(ended).getByText('YouTube')).toBeInTheDocument()
  expect(within(ended).getByText('Manual')).toBeInTheDocument()
  expect(within(ended).getByText('4')).toBeInTheDocument()
  expect(await screen.findByRole('button', { name: 'Start Manual Run for a whole Platform' })).toBeInTheDocument()
})
