import { expect, test, vi } from 'vitest'
import { useLoad } from './useLoad.ts'
import { fireEvent, render, screen } from './testing.ts'

function Screen({ id, load }: { id: string; load: (id: string) => Promise<unknown> }) {
  const { error, reload } = useLoad(() => load(id), [id])
  return (
    <>
      {error && <p role="alert">{error}</p>}
      <button type="button" onClick={reload}>Refresh</button>
    </>
  )
}

test('loads once when shown and again only when a dependency changes', async () => {
  const load = vi.fn(async () => {})
  const { rerender } = render(<Screen id="1" load={load} />)
  rerender(<Screen id="1" load={load} />)

  rerender(<Screen id="2" load={load} />)

  expect(load.mock.calls).toEqual([['1'], ['2']])
})

test('a failed load shows its message as the error', async () => {
  render(<Screen id="1" load={async () => { throw new Error('The server answered 500') }} />)

  expect(await screen.findByRole('alert')).toHaveTextContent('The server answered 500')
})

test('reload loads again, and a failure there shows as the error rather than being thrown', async () => {
  const load = vi.fn<(id: string) => Promise<unknown>>()
    .mockResolvedValueOnce(undefined)
    .mockRejectedValueOnce(new Error('Gone'))
  render(<Screen id="1" load={load} />)

  fireEvent.click(screen.getByRole('button', { name: 'Refresh' }))

  expect(await screen.findByRole('alert')).toHaveTextContent('Gone')
  expect(load).toHaveBeenCalledTimes(2)
})

test('a load that fails after the screen moved on to another dependency shows nothing', async () => {
  let failFirst: (failure: Error) => void = () => {}
  const load = vi.fn((id: string) => id === '1'
    ? new Promise((_, reject) => { failFirst = reject })
    : Promise.resolve())
  const { rerender } = render(<Screen id="1" load={load} />)
  rerender(<Screen id="2" load={load} />)

  failFirst(new Error('Brand 1 failed'))
  await new Promise((resolve) => setTimeout(resolve))

  expect(screen.queryByRole('alert')).not.toBeInTheDocument()
})
