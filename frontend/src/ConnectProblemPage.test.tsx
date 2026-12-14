import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import ConnectProblemPage from './ConnectProblemPage.tsx'
import { forgetCsrfToken } from './api.ts'
import { rememberConnectLink } from './connectLink.ts'
import { fireEvent, present, render, screen, waitFor } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

let problem: Response
let opened: string[]

beforeEach(() => {
  forgetCsrfToken()
  rememberConnectLink('link-token-1')
  opened = []
  problem = json({
    status: 400, detail: 'Please grant these permissions, then try again:',
    missingPermissions: ['View YouTube Analytics reports for your YouTube content'],
    retry: { platformKey: 'youtube' },
  }, 400)
  vi.stubGlobal('fetch', vi.fn(async (url: string) => {
    if (url === '/api/csrf') return json({ headerName: 'X-XSRF-TOKEN', token: 'token-1' })
    if (url === '/api/connect/problem') return problem
    return json({ consentPage: 'https://accounts.google.test/o/oauth2/auth?state=s2' })
  }))
  vi.stubGlobal('location', { ...window.location, assign: (url: string) => opened.push(url) })
})

afterEach(() => {
  vi.unstubAllGlobals()
  window.sessionStorage.clear()
})

test('says nothing was connected, why, and which permissions to grant', async () => {
  render(<ConnectProblemPage />)

  expect(screen.getByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeInTheDocument()
  expect(await screen.findByRole('alert')).toHaveTextContent('Please grant these permissions, then try again:')
  expect(screen.getByRole('listitem')).toHaveTextContent('View YouTube Analytics reports for your YouTube content')
})

test('Try again starts the same Platform Login again', async () => {
  render(<ConnectProblemPage />)

  fireEvent.click(await screen.findByRole('button', { name: 'Try again' }))

  await waitFor(() => expect(opened).toEqual(['https://accounts.google.test/o/oauth2/auth?state=s2']))
  const [, request] = present(vi.mocked(fetch).mock.calls.find(([url]) => url === '/api/connect/link-token-1/youtube'))
  expect(request?.method).toBe('POST')
})

test('Try again starts the Platform Login of the Connect Link this tab opened, never a token from the server', async () => {
  rememberConnectLink('link-token-2')

  render(<ConnectProblemPage />)
  fireEvent.click(await screen.findByRole('button', { name: 'Try again' }))

  await waitFor(() => expect(opened).toHaveLength(1))
  expect(fetch).toHaveBeenCalledWith('/api/connect/link-token-2/youtube', expect.anything())
})

test('without a Connect Link opened in this tab there is nothing to try again', async () => {
  window.sessionStorage.clear()

  render(<ConnectProblemPage />)

  expect(await screen.findByRole('alert')).toBeInTheDocument()
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
})

test('a problem the owner cannot retry offers no Try again', async () => {
  const detail = 'This sign-in does not belong to a Connect Link opened in this browser. Open your Connect Link again.'
  problem = json({ status: 400, detail, missingPermissions: [] }, 400)

  render(<ConnectProblemPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent(detail)
  expect(screen.queryByRole('button', { name: 'Try again' })).not.toBeInTheDocument()
  expect(screen.queryByRole('listitem')).not.toBeInTheDocument()
})

test('the problem is text only, never HTML', async () => {
  problem = json({ status: 400, detail: '<img src=x onerror=alert(1)>', missingPermissions: ['<b>p</b>'] }, 400)

  const { container } = render(<ConnectProblemPage />)

  expect(await screen.findByRole('alert')).toHaveTextContent('<img src=x onerror=alert(1)>')
  expect(container.querySelector('img, b')).toBeNull()
})
