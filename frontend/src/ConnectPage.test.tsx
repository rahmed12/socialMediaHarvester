import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ConnectPage from './ConnectPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { fireEvent, present, render, screen, waitFor } from './ui/testing.ts'

const LINK_TOKEN = 'link-token-1'
const OFFER = {
  brandName: 'NBA',
  platforms: [{ key: 'instagram', name: 'Instagram' }, { key: 'youtube', name: 'YouTube' }],
}

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

let offer: Response
let started: Response
let opened: string[]

beforeEach(() => {
  forgetCsrfToken()
  offer = json(OFFER)
  started = json({ consentPage: 'https://accounts.google.test/o/oauth2/auth?state=s' })
  opened = []
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/csrf') return json({ headerName: 'X-XSRF-TOKEN', token: 'token-1' })
    if (url === `/api/connect/${LINK_TOKEN}`) return offer
    return started
  }))
  vi.stubGlobal('location', { ...window.location, assign: (url: string) => opened.push(url) })
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('offers a Connect button for each Platform, naming the Brand whose team the owner shares with', async () => {
  render(<ConnectPage linkToken={LINK_TOKEN} />)

  expect(screen.getByRole('heading', { level: 1, name: 'Connect your accounts' })).toBeInTheDocument()
  expect(await screen.findByText(
    "Connect the accounts you want to share with NBA's team. You choose which accounts to connect after signing in.",
  )).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Connect Instagram' })).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Connect YouTube' })).toBeInTheDocument()
})

test('Connect starts the Platform Login with the CSRF token and opens the Platform\'s consent page', async () => {
  render(<ConnectPage linkToken={LINK_TOKEN} />)

  fireEvent.click(await screen.findByRole('button', { name: 'Connect YouTube' }))

  await waitFor(() => expect(opened).toEqual(['https://accounts.google.test/o/oauth2/auth?state=s']))
  const [, request] = present(vi.mocked(fetch).mock.calls.find(([url]) => url === `/api/connect/${LINK_TOKEN}/youtube`))
  expect(request?.method).toBe('POST')
  expect(new Headers(request?.headers).get('X-XSRF-TOKEN')).toBe('token-1')
})

test.each(['javascript:alert(1)', 'mailto:owner@example.com', 'brands', '/connect/other-link'])(
  'a consent page that is not a web address (%s) is never opened, and the owner is told',
  async (consentPage) => {
    started = json({ consentPage })
    render(<ConnectPage linkToken={LINK_TOKEN} />)

    fireEvent.click(await screen.findByRole('button', { name: 'Connect YouTube' }))

    expect(await screen.findByRole('alert'))
      .toHaveTextContent('The Platform\'s sign-in page could not be opened. Try again later.')
    expect(opened).toEqual([])
  },
)

test('says when no Platform can be connected', async () => {
  offer = json({ brandName: 'NBA', platforms: [] })

  render(<ConnectPage linkToken={LINK_TOKEN} />)

  expect(await screen.findByText('No Platform can be connected at the moment.')).toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
})

test('a link that is no longer usable says nothing was connected and why', async () => {
  offer = json({
    status: 404, detail: 'This Connect Link has expired or was cancelled. Ask the person who sent it for a new one.',
    missingPermissions: [],
  }, 404)

  render(<ConnectPage linkToken={LINK_TOKEN} />)

  expect(await screen.findByRole('alert')).toHaveTextContent(
    'This Connect Link has expired or was cancelled. Ask the person who sent it for a new one.')
  expect(screen.getByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
})

test('a Platform that cannot be connected at the moment says so', async () => {
  started = json({ status: 409, detail: 'YouTube cannot be connected at the moment.', missingPermissions: [] }, 409)
  render(<ConnectPage linkToken={LINK_TOKEN} />)

  fireEvent.click(await screen.findByRole('button', { name: 'Connect YouTube' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('YouTube cannot be connected at the moment.')
  expect(opened).toEqual([])
})

test('the Brand name and the link token are text and path segments only, never HTML or another path', async () => {
  const token = '../users?x=<b>'
  offer = json({ brandName: '<img src=x onerror=alert(1)>', platforms: [{ key: 'youtube', name: '<b>YouTube</b>' }] })
  vi.mocked(fetch).mockImplementation(async (url) => (url === '/api/csrf'
    ? json({ headerName: 'X-XSRF-TOKEN', token: 'token-1' })
    : offer))

  const { container } = render(<ConnectPage linkToken={token} />)

  expect(await screen.findByRole('button', { name: 'Connect <b>YouTube</b>' })).toBeInTheDocument()
  expect(container.querySelector('img, b')).toBeNull()
  expect(container.textContent).toContain('<img src=x onerror=alert(1)>')
  expect(fetch).toHaveBeenCalledWith(`/api/connect/${encodeURIComponent(token)}`, expect.anything())
})
