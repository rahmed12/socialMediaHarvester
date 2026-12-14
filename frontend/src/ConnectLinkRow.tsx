import { send } from './api.ts'
import { when } from './authorizations.ts'
import type { Child, Loaded } from './ui/index.ts'

// What a Connect Link table shows of one link.
export interface ConnectLink {
  id: number
  path: string
  createdAt: string
  expiresAt: string
  state: string
}

const STATE_LABELS: Record<string, string> = { USABLE: 'Usable', EXPIRED: 'Expired', CANCELLED: 'Cancelled' }

// One row of a Connect Link table: its address while it is Usable, its times and state, and Cancel for a Usable one.
// A table across Brands puts the link's Brand first. Cancelling runs through the screen's `change`, which reloads it.
interface Props {
  link: ConnectLink
  brand?: Child
  change: Loaded['change']
}

export default function ConnectLinkRow({ link, brand, change }: Props) {
  const cancel = () => change(() => send('DELETE', `/api/connect-links/${link.id}`))
  return (
    <tr>
      {brand !== undefined && <td>{brand}</td>}
      <td>
        {link.state === 'USABLE'
          ? <input readOnly aria-label={`Connect Link ${link.id}`} value={window.location.origin + link.path} />
          : '—'}
      </td>
      <td>{when(link.createdAt)}</td>
      <td>{when(link.expiresAt)}</td>
      <td>{STATE_LABELS[link.state] ?? link.state}</td>
      <td>
        {link.state === 'USABLE' && <button type="button" onClick={cancel}>Cancel link {link.id}</button>}
      </td>
    </tr>
  )
}
