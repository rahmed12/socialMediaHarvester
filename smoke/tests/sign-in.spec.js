import { test, expect } from '@playwright/test'
import { seed, signIn } from './seed.js'

test('a signed-out page request ends on the sign-in page', async ({ page }) => {
  await page.goto('/brands')

  await expect(page).toHaveURL(/\/login$/)
  await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible()
  await expect(page.getByRole('navigation', { name: 'Sidebar' })).toHaveCount(0)
})

test('a wrong password says so and stays on the sign-in page', async ({ page }) => {
  await page.goto('/login')
  await page.getByLabel('Email').fill(seed.accounts.VIEWER.email)
  await page.getByLabel('Password').fill('not-the-password')
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page.getByRole('alert')).toHaveText('Wrong email or password.')
  await expect(page).toHaveURL(/\/login$/)
})

test('signing out ends the session and says so', async ({ page }) => {
  await signIn(page, 'VIEWER')

  await page.getByRole('button', { name: 'Sign out' }).click()

  await expect(page.getByRole('status')).toHaveText('You have been signed out.')
  await expect(page.getByRole('heading', { level: 1, name: 'Sign in' })).toBeVisible()
  const me = await page.request.get('/api/me')
  expect(me.status()).toBe(401)
})
