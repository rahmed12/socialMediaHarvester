import { expect, test } from 'vitest'
import { brandPath, connectLinkPath, handlePath, isId, returnPath, signInPath } from './paths.ts'

test('a Brand\'s and a Handle\'s page', () => {
  expect(brandPath(7)).toBe('/brands/7')
  expect(handlePath(42)).toBe('/handles/42')
})

test('an id in a page path is a whole number', () => {
  expect(isId('42')).toBe(true)
  for (const notAnId of ['abc', '4a', '-1', '1.5', ' 1', '']) {
    expect(isId(notAnId), notAnId).toBe(false)
  }
})

test('the sign-in page carries the page asked for, except the start page', () => {
  expect(signInPath('/brands/7')).toBe('/login?next=%2Fbrands%2F7')
  expect(signInPath('/posts?brand=1&page=2')).toBe('/login?next=%2Fposts%3Fbrand%3D1%26page%3D2')
  expect(signInPath('/')).toBe('/login')
})

test('after sign-in the app returns to a path of its own', () => {
  expect(returnPath('?next=%2Fbrands%2F7')).toBe('/brands/7')
  expect(returnPath('?next=%2Fposts%3Fbrand%3D1')).toBe('/posts?brand=1')
})

test.each([
  ['no next', ''],
  ['an empty next', '?next='],
  ['another site', '?next=https%3A%2F%2Fevil.example%2F'],
  ['a scheme', '?next=javascript%3Aalert(1)'],
  ['a protocol-relative URL', '?next=%2F%2Fevil.example'],
  ['a backslash that browsers read as a slash', '?next=%2F%5Cevil.example'],
  ['a tab browsers drop', '?next=%2F%09%2Fevil.example'],
  ['a relative path', '?next=brands'],
])('after sign-in the app goes to the start page for %s', (_, search) => {
  expect(returnPath(search)).toBe('/')
})

test('a Connect Link\'s page keeps its token one path segment', () => {
  expect(connectLinkPath('link-token-1')).toBe('/connect/link-token-1')
  expect(connectLinkPath('a/../b?c')).toBe('/connect/a%2F..%2Fb%3Fc')
})
