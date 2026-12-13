import { ApiError, send } from './api.ts'
import { isSafeUrl } from './ui/index.ts'

// Starts the Platform Login and sends the owner to its consent page. The page comes from the backend; a script
// address is refused, so it can never run.
export async function startPlatformLogin(linkToken: string, platformKey: string): Promise<void> {
  const answer: { consentPage: string } | null = await send('POST',
    `/api/connect/${encodeURIComponent(linkToken)}/${encodeURIComponent(platformKey)}`)
  if (!answer) return
  if (!isSafeUrl(answer.consentPage)) {
    throw new ApiError('The Platform\'s sign-in page could not be opened. Try again later.', null)
  }
  window.location.assign(answer.consentPage)
}
