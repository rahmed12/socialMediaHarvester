import { ApiError, send } from './api.ts'

// Starts the Platform Login and sends the owner to its consent page. The page comes from the backend; anything but
// a web address is refused, so a script never runs and a bad answer says so instead of doing nothing.
export async function startPlatformLogin(linkToken: string, platformKey: string): Promise<void> {
  const answer: { consentPage: string } | null = await send('POST',
    `/api/connect/${encodeURIComponent(linkToken)}/${encodeURIComponent(platformKey)}`)
  if (!answer) return
  const consentPage = webAddress(answer.consentPage)
  if (!consentPage) {
    throw new ApiError('The Platform\'s sign-in page could not be opened. Try again later.', null)
  }
  window.location.assign(consentPage.href)
}

// A relative address would land on one of the app's own pages, which can't be a Platform's consent page.
function webAddress(address: string): URL | null {
  if (!URL.canParse(address)) return null
  const url = new URL(address)
  return url.protocol === 'https:' || url.protocol === 'http:' ? url : null
}
