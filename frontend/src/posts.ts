// Words and values shared by the Posts lists and the Post side panel.

export const POST_TYPES = ['VIDEO', 'SHORT', 'LIVE', 'IMAGE', 'CAROUSEL', 'REEL', 'TEXT', 'LINK', 'UNKNOWN']
export const POST_STATE_LABELS: Record<string, string> = { TRACKED: 'Tracked', FROZEN: 'Frozen', UNAVAILABLE: 'Unavailable' }
export const DATA_LABELS: Record<string, string> = { PUBLIC: 'Public', PRIVATE: 'Private' }

// A value the Platform didn't give is shown as a dash, never as 0.
export const NOT_GIVEN = '—'

export function shown(value: unknown): string {
  return value === null || value === undefined ? NOT_GIVEN : String(value)
}

// A Post's state; an Unavailable Post also says since when.
export function stateOf(post: { state: string; unavailableAt?: string | null }): string {
  const label = POST_STATE_LABELS[post.state] ?? post.state
  return post.unavailableAt ? `Unavailable since ${new Date(post.unavailableAt).toLocaleString()}` : label
}
