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
    // One popstate listener for all readers: the browser keeps one copy of the same listener, so each reader
    // adding and removing its own would let the first to unmount stop Back and Forward for the rest.
    if (listeners.size === 0) window.addEventListener('popstate', notify)
    listeners.add(update)
    update()
    return () => {
      listeners.delete(update)
      if (listeners.size === 0) window.removeEventListener('popstate', notify)
    }
  }, [])
  return path
}

export type Params = Record<string, string>

// The :params of `path` if it matches `pattern` segment by segment ("/brands/:brandId"), else null. A trailing slash
// is the same path without it; a segment that isn't valid percent-encoding matches nothing.
export function matchPath(pattern: string, path: string): Params | null {
  const wanted = pattern.split('/')
  const actual = (path.length > 1 && path.endsWith('/') ? path.slice(0, -1) : path).split('/')
  if (wanted.length !== actual.length) return null
  const params: Params = {}
  for (let i = 0; i < wanted.length; i++) {
    if (wanted[i].startsWith(':')) {
      const value = decoded(actual[i])
      if (value === null || actual[i] === '') return null
      params[wanted[i].slice(1)] = value
    }
    else if (wanted[i] !== actual[i]) return null
  }
  return params
}

function decoded(segment: string): string | null {
  try {
    return decodeURIComponent(segment)
  }
  catch {
    return null
  }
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
