import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import DataDeletionStatusPage from './DataDeletionStatusPage.tsx'
import { render, screen } from './ui/testing.ts'

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

function answerStatusWith(response: Response) {
  vi.stubGlobal('fetch', vi.fn(async () => response))
}

beforeEach(() => {
  answerStatusWith(json({ confirmationCode: 'Q2hhbmdlZA', requestedAt: '2026-01-01T09:05:30Z', completedAt: null }))
})

afterEach(() => {
  vi.unstubAllGlobals()
})

test('a waiting request shows its code, when it was requested and that it waits for the daily purge', async () => {
  render(<DataDeletionStatusPage confirmationCode="Q2hhbmdlZA" />)

  expect(screen.getByRole('heading', { level: 1, name: 'Data deletion request' })).toBeInTheDocument()
  expect(await screen.findByText('Q2hhbmdlZA')).toBeInTheDocument()
  expect(screen.getByText('2026-01-01 09:05 UTC')).toBeInTheDocument()
  expect(screen.getByRole('status'))
    .toHaveTextContent('Waiting for the next daily purge, which deletes the data within a day.')
  expect(fetch).toHaveBeenCalledWith('/api/data-deletion/Q2hhbmdlZA', expect.anything())
})

test('a completed request says when its data was deleted', async () => {
  answerStatusWith(json({
    confirmationCode: 'Q2hhbmdlZA', requestedAt: '2026-01-01T09:05:30Z', completedAt: '2026-01-02T03:00:59Z',
  }))

  render(<DataDeletionStatusPage confirmationCode="Q2hhbmdlZA" />)

  expect(await screen.findByRole('status')).toHaveTextContent(
    'Completed on 2026-01-02 03:00 UTC: the data we received under your authorizations has been deleted.')
})

test('an unknown confirmation code is said to have no deletion request', async () => {
  answerStatusWith(json({ status: 404, detail: 'No deletion request has this confirmation code' }, 404))

  render(<DataDeletionStatusPage confirmationCode="no-such-code" />)

  expect(await screen.findByRole('alert')).toHaveTextContent('No deletion request has this confirmation code')
  expect(screen.queryByRole('status')).not.toBeInTheDocument()
})

test('the code from the URL goes into the request path encoded and onto the page as text only', async () => {
  const code = '<img src=x onerror=alert(1)>/..'
  answerStatusWith(json({ confirmationCode: code, requestedAt: '2026-01-01T09:05:30Z', completedAt: null }))

  const { container } = render(<DataDeletionStatusPage confirmationCode={code} />)

  expect(await screen.findByText(code)).toBeInTheDocument()
  expect(container.querySelector('img')).toBeNull()
  expect(fetch).toHaveBeenCalledWith(`/api/data-deletion/${encodeURIComponent(code)}`, expect.anything())
})
