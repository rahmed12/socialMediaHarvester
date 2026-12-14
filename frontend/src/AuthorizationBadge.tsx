import StateChip from './StateChip.tsx'

// Authorized, Needs reconnect or Revoked, from the Handle's latest Authorization; nothing for a Handle never
// authorized.
export default function AuthorizationBadge({ handle }: { handle: { authorization?: string | null } }) {
  return handle.authorization ? <StateChip kind="authorization badge" state={handle.authorization} /> : null
}
