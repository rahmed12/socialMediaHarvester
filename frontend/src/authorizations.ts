// Shared words for Authorizations (ADR 0005), used by the Handle tables, the Authorization tab and the
// Authorizations & Connect Links screen.

export const AUTHORIZATION_STATE_LABELS: Record<string, string> = {
  ACTIVE: 'Active', EXPIRED: 'Expired', REVOKED: 'Revoked', REPLACED: 'Replaced',
}

// A Handle's badge, from its latest Authorization; a Handle never authorized has none.
export const AUTHORIZATION_BADGES: Record<string, { label: string; className: string }> = {
  AUTHORIZED: { label: 'Authorized', className: 'chip authorized' },
  NEEDS_RECONNECT: { label: 'Needs reconnect', className: 'chip problem' },
  REVOKED: { label: 'Revoked', className: 'chip' },
}

const DAY = 24 * 60 * 60 * 1000

// "in 20 days" until an Expired Authorization becomes Revoked; a started day counts as one.
export function revokedIn(revokesAt: string): string {
  const days = Math.ceil((new Date(revokesAt).getTime() - Date.now()) / DAY)
  if (days <= 0) return 'at the next check'
  return days === 1 ? 'in 1 day' : `in ${days} days`
}

export function grantedBy(authorization: { grantedByName: string; grantedByUserId: number | string }): string {
  return `${authorization.grantedByName} (${authorization.grantedByUserId})`
}

export function when(instant: string | null | undefined): string {
  return instant ? new Date(instant).toLocaleString() : '—'
}
