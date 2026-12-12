// A small router on the History API: path patterns with :params, navigate(), <Link>, and useLocation() for the
// components that pick a page from the path. The Back and Forward buttons (popstate) re-render them too.
import { batch, useEffect, useState } from './runtime.ts'
import type { DomProps } from './elements.ts'

const listeners = new Set<() => void>()

function notify() {
  batch(() => {
    for (const listener of listeners) listener()
  })
}

// Shows `to` (a path in this app) without loading a page; `replace` swaps the current history entry instead.
export function navigate(to: string, { replace = false }: { replace?: boolean } = {}): void {
  if (replace) window.history.replaceState(null, '', to)
  else window.history.pushState(null, '', to)
  notify()
}

// The current path (window.location.pathname); the component re-renders when it changes.
export function useLocation(): string {
  const [path, setPath] = useState(window.location.pathname)
  useEffect(() => {
    const update = () => setPath(window.location.pathname)
    listeners.add(update)
    window.addEventListener('popstate', notify)
    update()
    return () => {
      listeners.delete(update)
      window.removeEventListener('popstate', notify)
    }
  }, [])
  return path
}

export type Params = Record<string, string>

// The :params of `path` if it matches `pattern` segment by segment ("/brands/:brandId"), else null.
export function matchPath(pattern: string, path: string): Params | null {
  const wanted = pattern.split('/')
  const actual = path.split('/')
  if (wanted.length !== actual.length) return null
  const params: Params = {}
  for (let i = 0; i < wanted.length; i++) {
    if (wanted[i].startsWith(':')) {
      if (actual[i] === '') return null
      params[wanted[i].slice(1)] = decodeURIComponent(actual[i])
    }
    else if (wanted[i] !== actual[i]) return null
  }
  return params
}

// The first route whose path matches, with its params.
export function matchRoute<R extends { path: string }>(routes: readonly R[], path: string): { route: R; params: Params } | null {
  for (const route of routes) {
    const params = matchPath(route.path, path)
    if (params) return { route, params }
  }
  return null
}

// A link inside the app: a plain click navigates in the page; a click with a modifier key (new tab, new window) or
// another button is left to the browser.
export function Link({ to, onClick, ...rest }: DomProps<HTMLAnchorElement> & { to: string }) {
  const follow = (event: MouseEvent & { currentTarget: HTMLAnchorElement }) => {
    onClick?.(event)
    if (event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) {
      return
    }
    event.preventDefault()
    navigate(to)
  }
  return <a {...rest} href={to} onClick={follow} />
}
