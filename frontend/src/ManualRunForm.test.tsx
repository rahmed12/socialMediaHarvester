import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { WholePlatformManualRun } from './ManualRunForm.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, render, screen, within } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

let requests: { method: string; url: string; body?: unknown }[]

beforeEach(() => {
  forgetCsrfToken()
  requests = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    const method = options.method ?? 'GET'
    if (url === '/api/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' })
    if (url === '/api/platforms') {
      return json([
        { key: 'youtube', name: 'YouTube', enabled: true },
        { key: 'instagram', name: 'Instagram', enabled: false },
      ])
    }
    if (url.startsWith('/api/manual-runs/estimate?')) {
      requests.push({ method, url })
      return json([{
        platform: 'youtube', platformName: 'YouTube', handles: 2, handlesWithoutEstimate: 1, expectedCost: 12000,
        remainingReserve: 1000, remainingForManualRuns: 9996,
      }])
    }
    if (method === 'POST' && url === '/api/manual-runs') {
      requests.push({ method, url, body: JSON.parse(String(options.body)) })
      return json([{ id: 1 }, { id: 2 }], 201)
    }
    return json({ status: 404 }, 404)
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('an Operator queues a Manual Run on every active Handle of one switched-on Platform', async () => {
  const onStarted = vi.fn()
  render(<WholePlatformManualRun onStarted={onStarted} />)

  fireEvent.click(await screen.findByRole('button', { name: 'Start Manual Run for a whole Platform' }))
  const form = screen.getByRole('form', { name: 'Start Manual Run for a whole Platform' })
  expect(within(form).queryByRole('option', { name: 'Instagram' })).not.toBeInTheDocument()
  fireEvent.change(within(form).getByLabelText('Tracking Window Override in days (optional)'),
    { target: { value: '30' } })
  expect(await within(form).findByText(/YouTube: 2 Handles, expected cost 12,000 units \(1 with no run yet/))
    .toBeInTheDocument()
  expect(within(form).getByRole('note')).toHaveTextContent('More than is left today')
  fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))

  expect(await screen.findByRole('status')).toHaveTextContent('Queued 2 Collection Runs, ahead of scheduled runs.')
  expect(screen.queryByRole('form', { name: 'Start Manual Run for a whole Platform' })).not.toBeInTheDocument()
  expect(onStarted).toHaveBeenCalledOnce()
  expect(requests).toContainEqual({ method: 'GET', url: '/api/manual-runs/estimate?platform=youtube&overrideDays=30' })
  expect(requests).toContainEqual(
    { method: 'POST', url: '/api/manual-runs', body: { platform: 'youtube', overrideDays: 30 } })
})
