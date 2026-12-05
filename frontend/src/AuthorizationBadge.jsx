import { AUTHORIZATION_BADGES } from './authorizations.js'

// Authorized, Needs reconnect or Revoked, from the Handle's latest Authorization; nothing for a Handle never
// authorized.
export default function AuthorizationBadge({ handle }) {
  const badge = AUTHORIZATION_BADGES[handle.authorization]
  return badge ? <span className={badge.className}>{badge.label}</span> : null
}
