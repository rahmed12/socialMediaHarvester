import { fireEvent, render, screen, within } from './ui/testing.ts'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { navigate } from './ui/router.tsx'
import Sidebar from './Sidebar.tsx'
import type { Permission } from './permissions.ts'

function canOnly(...permissions: Permission[]) {
  return (permission: Permission) => permissions.includes(permission)
}

const ADMIN = () => true
const OPERATOR = canOnly('READ_DATA', 'WORK_ALERTS', 'SEE_RATE_LIMITS', 'SEE_COLLECTION_RUNS', 'START_RUNS')
const VIEWER = canOnly('READ_DATA')

function json(body: unknown) {
  return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
}

function alertsInStates(...states: string[]) {
  vi.stubGlobal('fetch', vi.fn(async (url: string) =>
    json(url === '/api/alerts' ? states.map((state, index) => ({ id: index + 1, kind: 'FAILED_RUN', state })) : [])))
}

beforeEach(() => {
  alertsInStates()
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('marks the page being shown as the current one', () => {
  navigate('/collection-runs')
  render(<Sidebar can={ADMIN} />)

  expect(screen.getByRole('link', { name: 'Collection Runs' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByRole('link', { name: 'Brands' })).not.toHaveAttribute('aria-current')
})

test('the current page follows navigation within the page', () => {
  navigate('/brands')
  render(<Sidebar can={ADMIN} />)

  fireEvent.click(screen.getByRole('link', { name: 'Users' }))

  expect(window.location.pathname).toBe('/users')
  expect(screen.getByRole('link', { name: 'Users' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByRole('link', { name: 'Brands' })).not.toHaveAttribute('aria-current')
})

test('a Brand\'s own page counts as being on Brands', () => {
  navigate('/brands/7')
  render(<Sidebar can={VIEWER} />)

  expect(screen.getByRole('link', { name: 'Brands' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByRole('link', { name: 'Handles' })).not.toHaveAttribute('aria-current')
})

test('shows how many Alerts are open next to Alerts', async () => {
  alertsInStates('OPEN', 'ACKNOWLEDGED', 'OPEN', 'CLOSED')

  navigate('/brands')
  render(<Sidebar can={OPERATOR} />)

  const alerts = await screen.findByRole('link', { name: 'Alerts, 2 open' })
  expect(within(alerts).getByText('2')).toHaveClass('chip', 'bad')
})

test('shows no count when no Alert is open', async () => {
  alertsInStates('ACKNOWLEDGED', 'CLOSED')

  navigate('/brands')
  render(<Sidebar can={OPERATOR} />)

  await vi.waitFor(() => expect(fetch).toHaveBeenCalledWith('/api/alerts', expect.anything()))
  expect(screen.getByRole('link', { name: 'Alerts' })).toBeInTheDocument()
})

test('a Viewer\'s sidebar does not ask for Alerts', () => {
  navigate('/brands')
  render(<Sidebar can={VIEWER} />)

  expect(fetch).not.toHaveBeenCalled()
})
