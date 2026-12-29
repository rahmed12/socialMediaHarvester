import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import ScheduleTab from './ScheduleTab.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, waitFor, within } from './ui/testing.ts'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const DAILY = {
  times: ['09:00'], dayRule: 'EVERY_DAY', weekdays: null, monthDays: null, everyDays: null, startDate: null,
  trackingWindowDays: 14, nextRunAt: '2026-01-01T09:00:00Z', longestGapHours: 24, gapLongerThanTrackingWindow: false,
  pushedTimes: [],
}
const PUSHED = {
  ...DAILY, times: ['09:10', '15:00'], nextRunAt: '2026-01-01T09:10:00Z',
  pushedTimes: [{ requested: '09:05', assigned: '09:10', pushedAt: '2026-01-01T00:00:00Z' }],
}
const EVERY_30_DAYS = {
  ...DAILY, dayRule: 'EVERY_N_DAYS', everyDays: 30, startDate: '2026-01-01', longestGapHours: 720,
  gapLongerThanTrackingWindow: true,
}

let saved: unknown

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

beforeEach(() => {
  forgetCsrfToken()
  saved = null
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    if (url === '/api/csrf') return json(CSRF)
    if (url === '/api/handles/7/schedule' && (options.method ?? 'GET') === 'GET') return json(DAILY)
    if (url === '/api/handles/7/tracking-window' && options.method === 'PUT') {
      const body = JSON.parse(options.body as string)
      saved = body
      return json({ ...DAILY, trackingWindowDays: body.days })
    }
    if (url === '/api/handles/7/schedule' && options.method === 'PUT') {
      saved = JSON.parse(options.body as string)
      return json(EVERY_30_DAYS)
    }
    return new Response(null, { status: 404 })
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('the tab shows the times, day rule, Tracking Window and next run', async () => {
  render(<ScheduleTab handleId="7" canChange={false} />)

  expect(await screen.findByText('Assigned times (UTC)')).toBeInTheDocument()
  expect(screen.getByText('09:00')).toBeInTheDocument()
  expect(screen.getByText('Every day')).toBeInTheDocument()
  expect(screen.getByText('14 days')).toBeInTheDocument()
  expect(screen.getByText('Thu, 01 Jan 2026 09:00:00 GMT')).toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Edit Collection Schedule' })).not.toBeInTheDocument()
})

test('an Admin saves every N days and is warned when the gap is longer than the Tracking Window', async () => {
  render(<ScheduleTab handleId="7" canChange />)

  fireEvent.change(await screen.findByLabelText('Day rule'), { target: { value: 'EVERY_N_DAYS' } })
  fireEvent.change(screen.getByLabelText('Every N days'), { target: { value: '30' } })
  fireEvent.change(screen.getByLabelText('Start date'), { target: { value: '2026-01-01' } })
  fireEvent.click(screen.getByRole('button', { name: 'Save schedule' }))

  expect(await screen.findByRole('note')).toHaveTextContent(
    'The longest gap between runs (30 days) is longer than the Tracking Window (14 days)')
  expect(screen.getByText('Every 30 days from 2026-01-01')).toBeInTheDocument()
  expect(saved).toEqual({ times: ['09:00'], dayRule: 'EVERY_N_DAYS', everyDays: 30, startDate: '2026-01-01' })
})

test('the tab shows a time pushed to a later slot and offers no way to pin the time entered', async () => {
  vi.mocked(fetch).mockImplementation(async (url) => (url === '/api/handles/7/schedule' ? json(PUSHED) : json(CSRF)))

  render(<ScheduleTab handleId="7" canChange />)

  expect(await screen.findByText('09:10, 15:00')).toBeInTheDocument()
  expect(screen.getByRole('status')).toHaveTextContent(
    '09:05 was moved to 09:10: its slot had no room for this Handle\'s expected cost.')
  expect(screen.queryByRole('checkbox', { name: /pin/i })).not.toBeInTheDocument()
})

test("an Admin sets the Handle's own Tracking Window", async () => {
  render(<ScheduleTab handleId="7" canChange />)

  const form = await screen.findByRole('form', { name: 'Edit Tracking Window' })
  fireEvent.change(within(form).getByLabelText('Tracking Window in days'), { target: { value: '30' } })
  fireEvent.click(within(form).getByRole('button', { name: 'Save Tracking Window' }))

  expect(await screen.findByText('30 days')).toBeInTheDocument()
  expect(saved).toEqual({ days: 30 })
})

test('a Viewer cannot change the Tracking Window', async () => {
  render(<ScheduleTab handleId="7" canChange={false} />)

  expect(await screen.findByText('14 days')).toBeInTheDocument()
  expect(screen.queryByRole('form', { name: 'Edit Tracking Window' })).not.toBeInTheDocument()
})

describe('when saves are answered out of order', () => {
  const TRACKING_WINDOW_URL = '/api/handles/7/tracking-window'
  const SCHEDULE_URL = '/api/handles/7/schedule'

  let pendingSaves: Map<string, (response: Response) => void>

  beforeEach(() => {
    pendingSaves = new Map()
    vi.stubGlobal('fetch', vi.fn((url: string, options: RequestInit = {}) => {
      if (options.method === 'PUT') return new Promise<Response>((resolve) => { pendingSaves.set(url, resolve) })
      return Promise.resolve(json(url === '/api/csrf' ? CSRF : DAILY))
    }))
  })

  function letLateAnswersArrive() {
    return new Promise((resolve) => setTimeout(resolve, 0))
  }

  async function answerSave(url: string, response: Response) {
    present(pendingSaves.get(url))(response)
    await letLateAnswersArrive()
  }

  async function saveTrackingWindowThenTimes() {
    render(<ScheduleTab handleId="7" canChange />)
    fireEvent.change(await screen.findByLabelText('Tracking Window in days'), { target: { value: '30' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save Tracking Window' }))
    fireEvent.change(screen.getByLabelText(/^Times/), { target: { value: '15:00' } })
    fireEvent.click(screen.getByRole('button', { name: 'Save schedule' }))
    await waitFor(() => expect([...pendingSaves.keys()]).toEqual([TRACKING_WINDOW_URL, SCHEDULE_URL]))
  }

  test('the times of the later save stay, though the earlier save is answered last', async () => {
    await saveTrackingWindowThenTimes()

    await answerSave(SCHEDULE_URL, json({ ...DAILY, times: ['15:00'], trackingWindowDays: 30 }))
    await answerSave(TRACKING_WINDOW_URL, json({ ...DAILY, times: ['09:00'], trackingWindowDays: 30 }))

    expect(screen.getByText('15:00')).toBeInTheDocument()
    expect(screen.queryByText('09:00')).not.toBeInTheDocument()
  })

  test('an earlier save answered after the later one failed is shown next to the error', async () => {
    await saveTrackingWindowThenTimes()

    await answerSave(SCHEDULE_URL, json({ status: 400, detail: 'Schedule refused' }, 400))
    await answerSave(TRACKING_WINDOW_URL, json({ ...DAILY, trackingWindowDays: 30 }))

    expect(screen.getByText('30 days')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Schedule refused')
  })

  test('an earlier save that fails last still shows its error', async () => {
    await saveTrackingWindowThenTimes()

    await answerSave(SCHEDULE_URL, json({ ...DAILY, times: ['15:00'] }))
    await answerSave(TRACKING_WINDOW_URL, json({ status: 503, detail: 'Tracking Window not saved' }, 503))

    expect(screen.getByText('15:00')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Tracking Window not saved')
  })
})
