// The app and data the Java side (smoke.RoleSmokeIT) started and seeded: base URL, one account per role, the Brand,
// Handle and Post it collected, and the username that acknowledged an Alert. Passed as JSON in HARVESTER_SMOKE_SEED.
const text = process.env.HARVESTER_SMOKE_SEED
if (!text) {
  throw new Error('HARVESTER_SMOKE_SEED is not set. Run the smoke tests with ./mvnw verify -Psmoke (README).')
}

export const seed = JSON.parse(text)

// Signs in through the frontend's sign-in page and waits for the app to load.
export async function signIn(page, role) {
  const account = seed.accounts[role]
  await page.goto('/login')
  await page.getByLabel('Email').fill(account.email)
  await page.getByLabel('Password').fill(account.password)
  await page.getByRole('button', { name: 'Sign in' }).click()
  await page.getByRole('navigation', { name: 'Sidebar' }).waitFor()
}
