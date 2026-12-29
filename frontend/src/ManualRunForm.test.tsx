import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import ManualRunForm, { WholePlatformManualRun } from './ManualRunForm.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, render, screen, waitFor, within } from './ui/testing.ts'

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

// One Handle or one Brand, as the Handle and Brand pages start it.
describe('on one Handle or one Brand', () => {
  const YOUTUBE = { key: 'youtube', name: 'YouTube' }
  let estimate: Record<string, unknown>
  let queued: unknown[]

  beforeEach(() => {
    estimate = {
      platform: 'youtube', platformName: 'YouTube', handles: 1, expectedCost: 4, handlesWithoutEstimate: 0,
      remainingReserve: 1000, remainingForManualRuns: 10000,
    }
    queued = [{ id: 9, handleId: 7, kind: 'MANUAL', status: 'QUEUED', trackingWindowDays: 14 }]
    vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
      const method = options.method ?? 'GET'
      if (url === '/api/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-token' })
      if (method === 'GET' && url.startsWith('/api/manual-runs/estimate?')) {
        requests.push({ method, url })
        return json([estimate])
      }
      requests.push({ method, url, body: options.body ? JSON.parse(options.body as string) : undefined })
      if (method === 'POST' && url === '/api/manual-runs') return json(queued, 202)
      return new Response(null, { status: 404 })
    }))
  })

  test('an Operator starts a Manual Run on the Brand, on all its Platforms or on one', async () => {
    render(<ManualRunForm label="Start Manual Run for this Brand" scope={{ brandId: 1 }} platforms={[YOUTUBE]} allPlatforms />)

    fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run for this Brand' }))
    const form = await screen.findByRole('form', { name: 'Start Manual Run for this Brand' })
    expect(await within(form).findByText(/YouTube: 1 Handle, expected cost 4 units/)).toBeInTheDocument()
    fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Queued 1 Collection Run')

    fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run for this Brand' }))
    const again = await screen.findByRole('form', { name: 'Start Manual Run for this Brand' })
    fireEvent.change(within(again).getByLabelText('Platform'), { target: { value: 'youtube' } })
    fireEvent.click(within(again).getByRole('button', { name: 'Queue Manual Run' }))

    await waitFor(() => expect(requests.filter((request) => request.method === 'POST')).toEqual([
      { method: 'POST', url: '/api/manual-runs', body: { brandId: 1 } },
      { method: 'POST', url: '/api/manual-runs', body: { brandId: 1, platform: 'youtube' } },
    ]))
  })

  test('an Operator sees the expected cost, then queues a Manual Run with a Tracking Window Override', async () => {
    estimate = { ...estimate, expectedCost: 29, remainingForManualRuns: 9996 }
    const onStarted = vi.fn()
    render(<ManualRunForm label="Start Manual Run" scope={{ handleId: 7 }} onStarted={onStarted} />)

    fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run' }))
    const form = await screen.findByRole('form', { name: 'Start Manual Run' })
    fireEvent.change(within(form).getByLabelText('Tracking Window Override in days (optional)'),
      { target: { value: '100' } })
    expect(await within(form).findByText(/expected cost 29 units\. Reserve left: 1,000 units; Manual Runs may use 9,996/))
      .toBeInTheDocument()
    fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Queued 1 Collection Run, ahead of scheduled runs.')
    expect(onStarted).toHaveBeenCalledOnce()
    expect(requests).toContainEqual({ method: 'GET', url: '/api/manual-runs/estimate?handleId=7&overrideDays=100' })
    expect(requests).toContainEqual(
      { method: 'POST', url: '/api/manual-runs', body: { handleId: 7, overrideDays: 100 } })
  })

  test('a cost above what is left today comes with a warning, and no active Handles queues nothing', async () => {
    estimate = { ...estimate, expectedCost: 20000 }
    queued = []
    render(<ManualRunForm label="Run @NBA" scope={{ handleId: 7 }} />)

    fireEvent.click(screen.getByRole('button', { name: 'Run @NBA' }))
    const form = await screen.findByRole('form', { name: 'Run @NBA' })
    expect(await within(form).findByRole('note')).toHaveTextContent('More than is left today')
    fireEvent.click(within(form).getByRole('button', { name: 'Queue Manual Run' }))

    expect(await screen.findByRole('status')).toHaveTextContent('No active Handles to run.')
  })
})

// Each change of Platform or Tracking Window Override asks for the estimate again; the answers may come back in any
// order, and only the latest request's answer is shown.
describe('when estimate answers come back out of order', () => {
  let pending: Map<string, { resolve: (response: Response) => void }>

  function answer(url: string, response: Response) {
    const request = pending.get(url)
    if (!request) throw new Error(`No pending request for ${url}`)
    request.resolve(response)
  }

  function estimateCosting(expectedCost: number) {
    return json([{
      platform: 'youtube', platformName: 'YouTube', handles: 1, handlesWithoutEstimate: 0, expectedCost,
      remainingReserve: null, remainingForManualRuns: null,
    }])
  }

  beforeEach(() => {
    pending = new Map()
    vi.stubGlobal('fetch', vi.fn((url: string) => new Promise<Response>((resolve) => {
      pending.set(url, { resolve })
    })))
  })

  async function openAndEnterOverride() {
    render(<ManualRunForm label="Start Manual Run" scope={{ handleId: 7 }} />)
    fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run' }))
    const form = await screen.findByRole('form', { name: 'Start Manual Run' })
    await waitFor(() => expect(pending.has('/api/manual-runs/estimate?handleId=7')).toBe(true))
    fireEvent.change(within(form).getByLabelText('Tracking Window Override in days (optional)'),
      { target: { value: '30' } })
    await waitFor(() => expect(pending.has('/api/manual-runs/estimate?handleId=7&overrideDays=30')).toBe(true))
    return form
  }

  test('the cost of the latest choice stays, though the older answer comes last', async () => {
    const form = await openAndEnterOverride()

    answer('/api/manual-runs/estimate?handleId=7&overrideDays=30', estimateCosting(30))
    expect(await within(form).findByText(/expected cost 30 units/)).toBeInTheDocument()
    answer('/api/manual-runs/estimate?handleId=7', estimateCosting(14))
    await new Promise((resolve) => setTimeout(resolve, 0))

    expect(within(form).getByText(/expected cost 30 units/)).toBeInTheDocument()
    expect(within(form).queryByText(/expected cost 14 units/)).not.toBeInTheDocument()
  })

  test('an older answer that comes while the latest is loading is not shown in its place', async () => {
    const form = await openAndEnterOverride()

    answer('/api/manual-runs/estimate?handleId=7', estimateCosting(14))
    await new Promise((resolve) => setTimeout(resolve, 0))
    expect(within(form).queryByText(/expected cost 14 units/)).not.toBeInTheDocument()
    expect(within(form).getByText('Working out the expected cost…')).toBeInTheDocument()

    answer('/api/manual-runs/estimate?handleId=7&overrideDays=30', estimateCosting(30))
    expect(await within(form).findByText(/expected cost 30 units/)).toBeInTheDocument()
  })

  test('an older request that fails late shows no error', async () => {
    const form = await openAndEnterOverride()

    answer('/api/manual-runs/estimate?handleId=7&overrideDays=30', estimateCosting(30))
    expect(await within(form).findByText(/expected cost 30 units/)).toBeInTheDocument()
    answer('/api/manual-runs/estimate?handleId=7', json({ status: 503, detail: 'Old estimate failed' }, 503))
    await new Promise((resolve) => setTimeout(resolve, 0))

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(within(form).getByText(/expected cost 30 units/)).toBeInTheDocument()
  })

  test('an error from an earlier choice goes away once the form asks again', async () => {
    render(<ManualRunForm label="Start Manual Run" scope={{ handleId: 7 }} />)
    fireEvent.click(screen.getByRole('button', { name: 'Start Manual Run' }))
    const form = await screen.findByRole('form', { name: 'Start Manual Run' })
    await waitFor(() => expect(pending.has('/api/manual-runs/estimate?handleId=7')).toBe(true))
    answer('/api/manual-runs/estimate?handleId=7', json({ status: 503, detail: 'Old estimate failed' }, 503))
    expect(await screen.findByRole('alert')).toHaveTextContent('Old estimate failed')

    fireEvent.change(within(form).getByLabelText('Tracking Window Override in days (optional)'),
      { target: { value: '30' } })

    await waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
    answer('/api/manual-runs/estimate?handleId=7&overrideDays=30', estimateCosting(30))
    expect(await within(form).findByText(/expected cost 30 units/)).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  test('a failure of the latest request still shows its error', async () => {
    await openAndEnterOverride()

    answer('/api/manual-runs/estimate?handleId=7', estimateCosting(14))
    answer('/api/manual-runs/estimate?handleId=7&overrideDays=30',
      json({ status: 503, detail: 'Estimate failed' }, 503))

    expect(await screen.findByRole('alert')).toHaveTextContent('Estimate failed')
  })
})
