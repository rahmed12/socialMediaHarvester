import { fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ScheduleTab from './ScheduleTab.jsx'
import { forgetCsrfToken } from './api.js'

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-token' }
const DAILY = {
  times: ['09:00'], dayRule: 'EVERY_DAY', weekdays: null, monthDays: null, everyDays: null, startDate: null,
  trackingWindowDays: 14, nextRunAt: '2026-01-01T09:00:00Z', longestGapHours: 24, gapLongerThanTrackingWindow: false,
}
const EVERY_30_DAYS = {
  ...DAILY, dayRule: 'EVERY_N_DAYS', everyDays: 30, startDate: '2026-01-01', longestGapHours: 720,
  gapLongerThanTrackingWindow: true,
}

let saved

function json(body, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

beforeEach(() => {
  forgetCsrfToken()
  saved = null
  vi.stubGlobal('fetch', vi.fn(async (url, options = {}) => {
    if (url === '/api/csrf') return json(CSRF)
    if (url === '/api/handles/7/schedule' && (options.method ?? 'GET') === 'GET') return json(DAILY)
    if (url === '/api/handles/7/tracking-window' && options.method === 'PUT') {
      saved = JSON.parse(options.body)
      return json({ ...DAILY, trackingWindowDays: saved.days })
    }
    if (url === '/api/handles/7/schedule' && options.method === 'PUT') {
      saved = JSON.parse(options.body)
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

  expect(await screen.findByText('09:00')).toBeInTheDocument()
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
