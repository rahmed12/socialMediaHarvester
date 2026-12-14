// Testing Library for the app's own runtime: render() mounts a tree into the document, the queries, fireEvent and
// waitFor come from @testing-library/dom, and cleanup() (run after each test by setupTests.ts) unmounts everything.
import { createRoot, type Child, type Root } from './runtime.ts'

export * from '@testing-library/dom'

const mounted = new Set<{ root: Root; container: HTMLElement }>()

export interface Rendered {
  container: HTMLElement
  rerender(child: Child): void
  unmount(): void
}

export function render(child: Child): Rendered {
  const container = document.body.appendChild(document.createElement('div'))
  const root = createRoot(container)
  const entry = { root, container }
  mounted.add(entry)
  root.render(child)
  return {
    container,
    rerender: (next) => root.render(next),
    unmount: () => root.unmount(),
  }
}

export function cleanup(): void {
  for (const { root, container } of mounted) {
    root.unmount()
    container.remove()
  }
  mounted.clear()
}

// What a test expects to be there, such as a row or a request: a missing one fails the test here, by name.
export function present<T>(value: T | null | undefined): T {
  if (value === null || value === undefined) throw new Error(`Expected a value, found ${value}`)
  return value
}
