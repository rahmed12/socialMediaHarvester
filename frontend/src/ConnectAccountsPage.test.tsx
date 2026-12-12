import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ConnectAccountsPage from './ConnectAccountsPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, render, screen } from './ui/testing.ts'

const GRANT = {
  platformName: 'YouTube',
  grantedBy: 'Jane Owner',
  accounts: [{ accountId: 'UC-nba', name: '@nba' }, { accountId: 'UC-history', name: '@nbahistory' }],
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

let accounts: Response
let connected: Response

beforeEach(() => {
  forgetCsrfToken()
  accounts = json(GRANT)
  connected = json({ platformName: 'YouTube', connected: ['@nba'], linkToken: 'link-token-1' })
  vi.stubGlobal('fetch', vi.fn(async (url: string, options: RequestInit = {}) => {
    if (url === '/api/csrf') return json({ headerName: 'X-XSRF-TOKEN', token: 'token-1' })
    return (options.method ?? 'GET') === 'GET' ? accounts : connected
  }))
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.history.replaceState(null, '', '/')
})

test('lists the accounts of the Platform Login to tick, saying who signed in', async () => {
  render(<ConnectAccountsPage />)

  expect(await screen.findByRole('heading', { level: 1, name: 'Choose YouTube accounts to connect' }))
    .toBeInTheDocument()
  expect(screen.getByText('Signed in as Jane Owner. Only the accounts you tick are connected.')).toBeInTheDocument()
  expect(screen.getByRole('checkbox', { name: '@nba' })).not.toBeChecked()
  expect(screen.getByRole('checkbox', { name: '@nbahistory' })).not.toBeChecked()
  expect(fetch).toHaveBeenCalledWith('/api/connect/accounts', expect.anything())
})

test('connects the ticked accounts with the CSRF token and says which were connected', async () => {
  render(<ConnectAccountsPage />)

  fireEvent.click(await screen.findByRole('checkbox', { name: '@nba' }))
  fireEvent.click(screen.getByRole('button', { name: 'Connect the ticked accounts' }))

  expect(await screen.findByRole('heading', { level: 1, name: 'YouTube accounts connected' })).toBeInTheDocument()
  expect(screen.getByRole('listitem')).toHaveTextContent('@nba')
  expect(screen.getByRole('link', { name: 'Connect accounts on another Platform' }))
    .toHaveAttribute('href', '/connect/link-token-1')
  const [, request] = vi.mocked(fetch).mock.calls.find(([, options]) => options?.method === 'POST')!
  expect(new Headers(request?.headers).get('X-XSRF-TOKEN')).toBe('token-1')
  expect(JSON.parse(String(request?.body))).toEqual({ accountIds: ['UC-nba'] })
})

test('connecting nothing says nothing was connected', async () => {
  connected = json({ platformName: 'YouTube', connected: [], linkToken: 'link-token-1' })
  render(<ConnectAccountsPage />)

  fireEvent.click(await screen.findByRole('button', { name: 'Connect the ticked accounts' }))

  expect(await screen.findByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeInTheDocument()
  expect(screen.queryByRole('listitem')).not.toBeInTheDocument()
})

test('says when the login manages nothing that can be connected', async () => {
  accounts = json({ ...GRANT, accounts: [] })

  render(<ConnectAccountsPage />)

  expect(await screen.findByText('This account manages nothing that can be connected.')).toBeInTheDocument()
})

test('without a finished Platform Login in this browser, says to open the Connect Link again', async () => {
  const detail = 'This sign-in does not belong to a Connect Link opened in this browser. Open your Connect Link again.'
  accounts = json({ status: 400, detail, missingPermissions: [] }, 400)

  render(<ConnectAccountsPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent(detail)
  expect(screen.getByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeInTheDocument()
})

test('a link that expired before the pick says so', async () => {
  const detail = 'This Connect Link has expired or was cancelled. Ask the person who sent it for a new one.'
  connected = json({ status: 404, detail, missingPermissions: [] }, 404)
  render(<ConnectAccountsPage />)

  fireEvent.click(await screen.findByRole('button', { name: 'Connect the ticked accounts' }))

  expect(await screen.findByRole('alert')).toHaveTextContent(detail)
})

test('account and person names from the Platform are text only, never HTML', async () => {
  accounts = json({ platformName: 'YouTube', grantedBy: '<b>Jane</b>', accounts: [{ accountId: '1', name: '<img src=x>' }] })

  const { container } = render(<ConnectAccountsPage />)

  expect(await screen.findByRole('checkbox', { name: '<img src=x>' })).toBeInTheDocument()
  expect(container.querySelector('img, b')).toBeNull()
})
