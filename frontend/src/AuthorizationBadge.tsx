import { AUTHORIZATION_BADGES } from './authorizations.ts'

// Authorized, Needs reconnect or Revoked, from the Handle's latest Authorization; nothing for a Handle never
// authorized.
export default function AuthorizationBadge({ handle }: { handle: { authorization?: string | null } }) {
  const badge = handle.authorization ? AUTHORIZATION_BADGES[handle.authorization] : undefined
  return badge ? <span className={badge.className}>{badge.label}</span> : null
}
