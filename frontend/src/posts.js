// Words and values shared by the Posts lists and the Post side panel.

export const POST_TYPES = ['VIDEO', 'SHORT', 'LIVE', 'IMAGE', 'CAROUSEL', 'REEL', 'TEXT', 'LINK', 'UNKNOWN']
export const POST_STATE_LABELS = { TRACKED: 'Tracked', FROZEN: 'Frozen', UNAVAILABLE: 'Unavailable' }
export const DATA_LABELS = { PUBLIC: 'Public', PRIVATE: 'Private' }

// A value the Platform didn't give is shown as a dash, never as 0.
export const NOT_GIVEN = '—'

export function shown(value) {
  return value === null || value === undefined ? NOT_GIVEN : String(value)
}

// A Post's state; an Unavailable Post also says since when.
export function stateOf(post) {
  const label = POST_STATE_LABELS[post.state] ?? post.state
  return post.unavailableAt ? `Unavailable since ${new Date(post.unavailableAt).toLocaleString()}` : label
}
