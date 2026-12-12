import { test, expect } from '@playwright/test'
import { seed, signIn } from './seed.js'

// Account owners and Meta are not users of the app: their pages open signed out, without going to the sign-in page.

test('an account owner opens a Connect Link signed out and sees what it connects to', async ({ page, browser }) => {
  await signIn(page, 'ADMIN')
  const csrf = await (await page.request.get('/api/csrf')).json()
  const created = await page.request.post(`/api/brands/${seed.brand.id}/connect-links`,
    { headers: { [csrf.headerName]: csrf.token } })
  expect(created.status()).toBe(201)
  const { path } = await created.json()
  const owner = await (await browser.newContext()).newPage()

  await owner.goto(path)

  await expect(owner.getByRole('heading', { level: 1, name: 'Connect your accounts' })).toBeVisible()
  await expect(owner.getByText(`Connect the accounts you want to share with ${seed.brand.name}'s team.`))
    .toBeVisible()
  expect(new URL(owner.url()).pathname).toBe(path)
})

test('an unknown Connect Link says nothing was connected and why', async ({ page }) => {
  await page.goto('/connect/no-such-link')

  await expect(page.getByRole('heading', { level: 1, name: 'Nothing was connected' })).toBeVisible()
  await expect(page.getByRole('alert')).toHaveText(
    'This Connect Link has expired or was cancelled. Ask the person who sent it for a new one')
})

test('coming back from a Platform without a Platform Login under way says to open the Connect Link again', async ({ page }) => {
  await page.goto('/connect/callback/youtube?code=c&state=s')

  await expect(page).toHaveURL(/\/connect\/problem$/)
  await expect(page.getByRole('alert')).toHaveText(
    'This sign-in does not belong to a Connect Link opened in this browser. Open your Connect Link again')
})

test('the status page of an unknown data deletion request says there is none', async ({ page }) => {
  await page.goto('/data-deletion/no-such-code')

  await expect(page.getByRole('heading', { level: 1, name: 'Data deletion request' })).toBeVisible()
  await expect(page.getByRole('alert')).toHaveText('No deletion request has this confirmation code')
})
