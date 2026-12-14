import { afterEach, expect, test } from 'vitest'
import { Link, matchPath, matchRoute, navigate, useLocation } from './router.tsx'
import { fireEvent, render, screen } from './testing.ts'

afterEach(() => window.history.replaceState(null, '', '/'))

test('a pattern matches a path segment by segment, capturing :params', () => {
  expect(matchPath('/brands/:brandId', '/brands/42')).toEqual({ brandId: '42' })
  expect(matchPath('/brands/:brandId/handles/:handleId', '/brands/4/handles/a%20b')).toEqual({ brandId: '4', handleId: 'a b' })
  expect(matchPath('/brands', '/brands')).toEqual({})
  expect(matchPath('/brands/:brandId', '/brands')).toBeNull()
  expect(matchPath('/brands/:brandId', '/brands/42/edit')).toBeNull()
  expect(matchPath('/brands', '/handles')).toBeNull()
})

test('a path that is not valid percent-encoding matches nothing, so the page is not found', () => {
  expect(matchPath('/brands/:brandId', '/brands/%E0')).toBeNull()
})

test('a trailing slash is the same path as without it', () => {
  expect(matchPath('/brands', '/brands/')).toEqual({})
  expect(matchPath('/brands/:brandId', '/brands/7/')).toEqual({ brandId: '7' })
  expect(matchPath('/', '/')).toEqual({})
  expect(matchPath('/brands/:brandId', '/brands//')).toBeNull()
})

test('the first route that matches wins', () => {
  const routes = [{ path: '/brands', name: 'list' }, { path: '/brands/:id', name: 'one' }]

  expect(matchRoute(routes, '/brands/7')).toEqual({ route: routes[1], params: { id: '7' } })
  expect(matchRoute(routes, '/nowhere')).toBeNull()
})

function Pages() {
  const path = useLocation()
  const brand = matchPath('/brands/:brandId', path)
  return (
    <>
      <nav><Link to="/brands/7">Brand 7</Link></nav>
      <h1>{brand ? `Brand ${brand.brandId}` : 'Home'}</h1>
    </>
  )
}

test('a Link navigates in the page, and the components reading the location re-render', () => {
  render(<Pages />)

  fireEvent.click(screen.getByRole('link', { name: 'Brand 7' }))

  expect(window.location.pathname).toBe('/brands/7')
  expect(screen.getByRole('heading')).toHaveTextContent('Brand 7')
  expect(screen.getByRole('link', { name: 'Brand 7' })).toHaveAttribute('href', '/brands/7')
})

test('navigate() and the browser Back button both re-render', () => {
  render(<Pages />)

  navigate('/brands/3')
  expect(screen.getByRole('heading')).toHaveTextContent('Brand 3')

  window.history.replaceState(null, '', '/')
  window.dispatchEvent(new PopStateEvent('popstate'))
  expect(screen.getByRole('heading')).toHaveTextContent('Home')
})

test('the Back button still re-renders one reader of the location after another one unmounts', () => {
  const signedOut = render(<Pages />)
  render(<Pages />)
  signedOut.unmount()

  navigate('/brands/3')
  window.history.replaceState(null, '', '/')
  window.dispatchEvent(new PopStateEvent('popstate'))

  expect(screen.getByRole('heading')).toHaveTextContent('Home')
})

test('a Link clicked with a modifier key is left to the browser', () => {
  render(<Pages />)
  // Stands in for the browser, which opens the link in a new tab; jsdom would try to load it in this one.
  let leftToBrowser = false
  const browser = (event: Event) => {
    leftToBrowser = !event.defaultPrevented
    event.preventDefault()
  }
  document.addEventListener('click', browser)

  try {
    fireEvent.click(screen.getByRole('link', { name: 'Brand 7' }), { ctrlKey: true })
  }
  finally {
    document.removeEventListener('click', browser)
  }

  expect(leftToBrowser).toBe(true)
  expect(window.location.pathname).toBe('/')
})
