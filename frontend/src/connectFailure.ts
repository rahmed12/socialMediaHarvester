import { ApiError } from './api.ts'

// What went wrong on a Connect step, as the Connect screens show it, and the Platform Login the owner may start again.
export interface ConnectFailure {
  message: string
  missingPermissions: string[]
  retry: { platformKey: string } | null
}

export function connectFailureOf(failure: Error): ConnectFailure {
  const problem = failure instanceof ApiError ? failure.problem : null
  const missing = problem?.missingPermissions
  const retry = problem?.retry as ConnectFailure['retry'] | undefined
  return {
    message: failure.message,
    missingPermissions: Array.isArray(missing) ? missing.map(String) : [],
    retry: retry && typeof retry.platformKey === 'string' ? { platformKey: retry.platformKey } : null,
  }
}
