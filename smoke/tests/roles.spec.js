import { test, expect } from '@playwright/test'
import { ACTIONS, PAGES, ROLES, canUse } from './roles.js'
import { seed, signIn } from './seed.js'

const NOT_AVAILABLE = 'Not available to your role'
// An email address: something other than a space right before and right after an "@", as in "admin@localhost".
// A Handle such as "@NBA" starts the text or follows a space, so it is not one.
const EMAIL = /[^\s@]+@[^\s@]+/
const valueOf = (field) => (typeof field === 'function' ? field(seed) : field)

for (const role of ROLES) {
  test.describe(`signed in as ${role}`, () => {
    test.beforeEach(async ({ page }) => {
      await signIn(page, role)
    })

    test('the sidebar shows the items of the role and hides the others', async ({ page }) => {
      const sidebar = page.getByRole('navigation', { name: 'Sidebar' })
      for (const { sidebar: label, role: needed } of PAGES.filter((p) => p.sidebar)) {
        const link = sidebar.getByRole('link', { name: label, exact: true })
        if (canUse(role, needed)) {
          await expect(link, `${label} shown`).toBeVisible()
        } else {
          await expect(link, `${label} hidden`).toHaveCount(0)
        }
      }
    })

    test('a link to each page opens it, or says "Not available to your role"', async ({ page }) => {
      for (const { path, heading, role: needed } of PAGES) {
        await page.goto(path(seed))
        if (canUse(role, needed)) {
          await expect(page.getByRole('heading', { level: 1, name: valueOf(heading), exact: true }),
            `${path(seed)} opens`).toBeVisible()
          await expect(page.getByText(NOT_AVAILABLE)).toHaveCount(0)
          await expectNoEmailShown(page, path(seed))
        } else {
          await expect(page.getByRole('heading', { level: 1, name: NOT_AVAILABLE }),
            `${path(seed)} refused`).toBeVisible()
        }
      }
    })

    test('actions are shown only to the roles allowed them', async ({ page }) => {
      for (const action of ACTIONS) {
        await page.goto(action.page(seed))
        // Controls appear with the page's data, so wait for it before checking one is absent.
        await expect(page.getByRole('heading', { level: 1, name: headingOf(action.page(seed)), exact: true }))
          .toBeVisible()
        if (action.tab) {
          await page.getByRole('tab', { name: action.tab, exact: true }).click()
          await expect(page.getByText(action.ready, { exact: true })).toBeVisible()
        }
        const control = page.getByRole(action.control, { name: action.name(seed), exact: true })
        if (canUse(role, action.role)) {
          await expect(control, `${action.name(seed)} shown`).toBeVisible()
        } else {
          await expect(control, `${action.name(seed)} hidden`).toHaveCount(0)
        }
      }
    })

    if (canUse(role, 'OPERATOR')) {
      test('the Alerts screen names who acknowledged an Alert by username, not email', async ({ page }) => {
        await page.goto('/alerts')
        const acknowledgedBy = new RegExp(` by ${seed.acknowledgedBy.replaceAll('.', '\\.')}$`)
        await expect(page.getByRole('cell', { name: acknowledgedBy })).toBeVisible()
        await expectNoEmailShown(page, '/alerts with an acknowledged Alert')
      })
    }

    test(`a Post opens in the side panel${role === 'ADMIN' ? ' with' : ' without'} its Raw Payload`,
      async ({ page }) => {
        await page.goto('/posts')
        await page.getByRole('button', { name: seed.post.title, exact: true }).click()
        const panel = page.getByRole('complementary', { name: seed.post.title })
        await expect(panel).toBeVisible()
        await expect(panel.getByRole('table', { name: 'Metric Snapshots' })).toBeVisible()
        await expectNoEmailShown(page, `${seed.post.title} side panel`)
        const rawPayload = panel.getByRole('heading', { name: 'Latest Raw Payload' })
        if (role === 'ADMIN') {
          await expect(rawPayload).toBeVisible()
          await expect(panel.locator('pre.raw-payload')).toContainText(seed.post.platformPostId)
        } else {
          await expect(rawPayload).toHaveCount(0)
          const answer = await page.request.get(`/api/posts/${seed.post.id}/raw-payload`)
          expect(answer.status()).toBe(403)
        }
      })
  })
}

// Emails never leave the server (issue #106): once a screen has loaded its data, none of its text is an email.
async function expectNoEmailShown(page, screen) {
  await page.waitForLoadState('networkidle')
  const text = await page.locator('body').innerText()
  expect(text.match(EMAIL)?.[0], `${screen} shows no email`).toBeUndefined()
}

function headingOf(path) {
  return valueOf(PAGES.find((p) => p.path(seed) === path).heading)
}
