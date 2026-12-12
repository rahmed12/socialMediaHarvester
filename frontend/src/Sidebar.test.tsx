import { render, screen, within } from './ui/testing.ts'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import Sidebar from './Sidebar.tsx'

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
})

test('marks the page being shown as the current one', () => {
  render(<Sidebar role="ADMIN" currentPath="/collection-runs" />)

  expect(screen.getByRole('link', { name: 'Collection Runs' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByRole('link', { name: 'Brands' })).not.toHaveAttribute('aria-current')
})

test('a Brand\'s own page counts as being on Brands', () => {
  render(<Sidebar role="VIEWER" currentPath="/brands/7" />)

  expect(screen.getByRole('link', { name: 'Brands' })).toHaveAttribute('aria-current', 'page')
  expect(screen.getByRole('link', { name: 'Handles' })).not.toHaveAttribute('aria-current')
})

test('shows how many Alerts are open next to Alerts', async () => {
  alertsInStates('OPEN', 'ACKNOWLEDGED', 'OPEN', 'CLOSED')

  render(<Sidebar role="OPERATOR" currentPath="/brands" />)

  const alerts = await screen.findByRole('link', { name: 'Alerts, 2 open' })
  expect(within(alerts).getByText('2')).toHaveClass('chip', 'bad')
})

test('shows no count when no Alert is open', async () => {
  alertsInStates('ACKNOWLEDGED', 'CLOSED')

  render(<Sidebar role="OPERATOR" currentPath="/brands" />)

  await vi.waitFor(() => expect(fetch).toHaveBeenCalledWith('/api/alerts', expect.anything()))
  expect(screen.getByRole('link', { name: 'Alerts' })).toBeInTheDocument()
})

test('a Viewer\'s sidebar does not ask for Alerts', () => {
  render(<Sidebar role="VIEWER" currentPath="/brands" />)

  expect(fetch).not.toHaveBeenCalled()
})
