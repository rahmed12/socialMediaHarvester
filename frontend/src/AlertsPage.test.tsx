import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import AlertsPage from './AlertsPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, within } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

const STOPPED = {
  id: 1, kind: 'STOPPED_HANDLE', level: 'RED', state: 'OPEN', handleId: 7, handleName: '@NBA',
  message: '@NBA is a Stopped Handle', raisedAt: '2026-01-01T00:00:00Z',
}
const PURGE = {
  id: 2, kind: 'PURGE_FAILED', level: 'RED', state: 'ACKNOWLEDGED', handleId: null, handleName: null,
  message: 'The daily purge due at 2026-01-01T03:00:00Z failed', raisedAt: '2026-01-01T03:01:00Z',
  acknowledgedAt: '2026-01-01T04:00:00Z', acknowledgedBy: 'sam.operator',
}
const FAILED = {
  id: 3, kind: 'FAILED_RUN', level: 'YELLOW', state: 'CLOSED', handleId: 8, handleName: '@WNBA',
  message: 'Collection Run #4 of @WNBA failed', raisedAt: '2025-12-31T09:00:00Z', closedAt: '2025-12-31T10:00:00Z',
}

let alerts: object[]

beforeEach(() => {
  forgetCsrfToken()
  alerts = [STOPPED, PURGE, FAILED]
  vi.stubGlobal('fetch', vi.fn(async (url: string, options?: RequestInit) => {
    if (url === '/api/csrf') {
      return json({ headerName: 'X-XSRF-TOKEN', token: 'token' })
    }
    if (url === '/api/alerts') {
      return json(alerts)
    }
    if (url === '/api/alerts/1/acknowledgement' && options?.method === 'POST') {
      const acknowledged = { ...STOPPED, state: 'ACKNOWLEDGED', acknowledgedAt: '2026-01-01T00:05:00Z',
        acknowledgedBy: 'jo_admin' }
      alerts = [acknowledged, PURGE, FAILED]
      return json(acknowledged)
    }
    return json({ status: 404 }, 404)
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('shows open, acknowledged and closed alerts apart', async () => {
  render(<AlertsPage />)

  expect(screen.getByRole('heading', { name: 'Alerts', level: 1 })).toBeInTheDocument()
  const open = screen.getByRole('region', { name: 'Open' })
  const stopped = await within(open).findByRole('row', { name: /Stopped Handle/ })
  expect(within(stopped).getByRole('link', { name: '@NBA' })).toHaveAttribute('href', '/handles/7')
  expect(within(stopped).getByText('@NBA is a Stopped Handle')).toBeInTheDocument()

  const acknowledged = screen.getByRole('region', { name: 'Acknowledged' })
  const purge = within(acknowledged).getByRole('row', { name: /Purge failed/ })
  expect(within(purge).getByText(/by sam\.operator$/)).toBeInTheDocument()
  expect(within(acknowledged).queryByRole('button', { name: 'Acknowledge' })).not.toBeInTheDocument()

  const closed = screen.getByRole('region', { name: 'Closed' })
  expect(within(closed).getByRole('row', { name: /Failed run/ })).toBeInTheDocument()
})

test('each alert shows its level as a chip beside its kind, in every section', async () => {
  render(<AlertsPage />)
  const open = screen.getByRole('region', { name: 'Open' })
  const stopped = await within(open).findByRole('row', { name: /Stopped Handle/ })
  const acknowledged = screen.getByRole('region', { name: 'Acknowledged' })
  const purge = within(acknowledged).getByRole('row', { name: /Purge failed/ })
  const closed = screen.getByRole('region', { name: 'Closed' })
  const failed = within(closed).getByRole('row', { name: /Failed run/ })

  expect(within(kindCell(stopped, 'Stopped Handle')).getByText('Red')).toHaveClass('chip', 'bad')
  expect(within(kindCell(purge, 'Purge failed')).getByText('Red')).toHaveClass('chip', 'bad')
  expect(within(kindCell(failed, 'Failed run')).getByText('Yellow')).toHaveClass('chip', 'warn')
})

function kindCell(row: HTMLElement, kind: string) {
  return present(within(row).getByText(kind).closest('td'))
}

test('an alert about an Expired Authorization shows that kind by name', async () => {
  alerts = [{
    id: 4, kind: 'EXPIRED_AUTHORIZATION', level: 'RED', state: 'OPEN', handleId: null, handleName: null,
    message: 'The Authorization for Twitter has expired', raisedAt: '2026-01-01T05:00:00Z',
  }]

  render(<AlertsPage />)
  const open = screen.getByRole('region', { name: 'Open' })
  const expired = await within(open).findByRole('row', { name: /Expired Authorization/ })

  expect(within(kindCell(expired, 'Expired Authorization')).getByText('Red')).toHaveClass('chip', 'bad')
  expect(within(expired).queryByText('EXPIRED_AUTHORIZATION')).not.toBeInTheDocument()
})

test('an open alert\'s kind chip has no colour; only its level chip has one', async () => {
  alerts = [{ ...FAILED, state: 'OPEN', closedAt: null }]

  render(<AlertsPage />)
  const open = screen.getByRole('region', { name: 'Open' })
  const failed = await within(open).findByRole('row', { name: /Failed run/ })

  expect(within(failed).getByText('Failed run')).not.toHaveClass('bad')
  expect(within(failed).getByText('Yellow')).toHaveClass('chip', 'warn')
})

test('acknowledging an open alert moves it to the acknowledged ones', async () => {
  render(<AlertsPage />)
  const open = screen.getByRole('region', { name: 'Open' })
  const stopped = await within(open).findByRole('row', { name: /Stopped Handle/ })

  fireEvent.click(within(stopped).getByRole('button', { name: 'Acknowledge' }))

  expect(await within(open).findByText('No open alerts.')).toBeInTheDocument()
  const acknowledged = screen.getByRole('region', { name: 'Acknowledged' })
  const stoppedNow = within(acknowledged).getByRole('row', { name: /Stopped Handle/ })
  expect(within(stoppedNow).getByText(/by jo_admin$/)).toBeInTheDocument()
  expect(fetch).toHaveBeenCalledWith('/api/alerts/1/acknowledgement', expect.objectContaining({
    method: 'POST',
    headers: expect.objectContaining({ 'X-XSRF-TOKEN': 'token' }),
  }))
})

test('says so when the alerts cannot be read', async () => {
  vi.stubGlobal('fetch', vi.fn(async () => json({ status: 500, detail: 'Something went wrong' }, 500)))

  render(<AlertsPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('Something went wrong')
})
