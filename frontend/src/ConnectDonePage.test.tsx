import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ConnectDonePage from './ConnectDonePage.tsx'
import { rememberConnectLink } from './ConnectProblem.tsx'
import { render, screen } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

let done: Response

beforeEach(() => {
  rememberConnectLink('link-token-1')
  done = json({ platformName: 'YouTube', connected: ['@nba'] })
  vi.stubGlobal('fetch', vi.fn(async () => done))
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.sessionStorage.clear()
})

test('says which accounts were connected, as the server session remembers them, so a reload keeps it', async () => {
  render(<ConnectDonePage />)

  expect(await screen.findByRole('heading', { level: 1, name: 'YouTube accounts connected' })).toBeInTheDocument()
  expect(screen.getByRole('listitem')).toHaveTextContent('@nba')
  expect(fetch).toHaveBeenCalledWith('/api/connect/done', expect.anything())
})

test('links back to the Connect Link this tab opened, to connect another Platform', async () => {
  render(<ConnectDonePage />)

  expect(await screen.findByRole('link', { name: 'Connect accounts on another Platform' }))
    .toHaveAttribute('href', '/connect/link-token-1')
})

test('without a Connect Link opened in this tab there is no link back', async () => {
  window.sessionStorage.clear()

  render(<ConnectDonePage />)

  expect(await screen.findByRole('heading', { level: 1, name: 'YouTube accounts connected' })).toBeInTheDocument()
  expect(screen.queryByRole('link')).not.toBeInTheDocument()
})

test('connecting nothing says nothing was connected', async () => {
  done = json({ platformName: 'YouTube', connected: [] })

  render(<ConnectDonePage />)

  expect(await screen.findByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeInTheDocument()
  expect(screen.queryByRole('listitem')).not.toBeInTheDocument()
})

test('without a pick in this browser, says to open the Connect Link again', async () => {
  const detail = 'This sign-in does not belong to a Connect Link opened in this browser. Open your Connect Link again'
  done = json({ status: 400, detail }, 400)

  render(<ConnectDonePage />)

  expect(await screen.findByRole('alert')).toHaveTextContent(detail)
})

test('account names are text only, never HTML', async () => {
  done = json({ platformName: 'YouTube', connected: ['<img src=x>'] })

  const { container } = render(<ConnectDonePage />)

  expect(await screen.findByText('<img src=x>')).toBeInTheDocument()
  expect(container.querySelector('img')).toBeNull()
})
