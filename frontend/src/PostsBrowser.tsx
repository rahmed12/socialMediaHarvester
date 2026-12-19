import { getJson } from './api.ts'
import PostSidePanel from './PostSidePanel.tsx'
import { POST_STATE_LABELS, POST_TYPES, shown, stateOf } from './posts.ts'
import { useEffect, useState } from './ui/index.ts'

type Option = readonly [value: string, text: string]

const SORTS: Option[] = [
  ['NEWEST', 'Newest first'], ['OLDEST', 'Oldest first'], ['MOST_VIEWS', 'Most views'], ['MOST_LIKES', 'Most likes'],
  ['MOST_COMMENTS', 'Most comments'],
]
const DEFAULT_SORT = SORTS[0][0]
const METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares']] as const
// The server's default page size (harvester.post-list.default-page-size): a full page may have a next one.
const PAGE_SIZE = 50
const NO_FILTERS = { brandId: '', platform: '', postType: '', state: '', publishedFrom: '', publishedTo: '', sort: '' }
type Filters = typeof NO_FILTERS
type FilterName = keyof Filters

interface PostRow {
  id: number
  title?: string | null
  platformPostId: string
  handleName?: string
  platformName?: string
  publishedAt?: string | null
  postType: string
  state: string
  unavailableAt?: string | null
  latestMetrics?: Record<string, string | number | null | undefined> | null
}

interface PostsBrowserProps {
  handleId?: string | number
  canSeeRawPayloads?: boolean
}

// With a handleId it is that Handle's Posts tab; without one it is the Posts screen, which adds Brand and
// Platform filters; there is no free-text search.
export default function PostsBrowser({ handleId, canSeeRawPayloads = false }: PostsBrowserProps) {
  const acrossHandles = !handleId
  const [filters, setFilters] = useState<Filters>(NO_FILTERS)
  const [page, setPage] = useState(0)
  const [posts, setPosts] = useState<PostRow[]>([])
  const [openPostId, setOpenPostId] = useState<number | null>(null)
  const [error, setError] = useState<string | null>(null)

  const listUrl = postsUrl(handleId, filters, page)
  useEffect(() => {
    let cancelled = false
    getJson<PostRow[]>(listUrl)
      .then((body) => {
        if (cancelled) return
        setError(null)
        if (body) setPosts(body)
      })
      .catch((failure) => {
        if (cancelled) return
        setError(failure.message)
        setPosts([])
      })
    return () => { cancelled = true }
  }, [listUrl])

  const setFilter = (name: FilterName, value: string) => {
    setPage(0)
    setFilters((current) => ({ ...current, [name]: value }))
  }

  return (
    <div className="posts-browser">
      {error && <p role="alert" className="error">{error}</p>}
      <PostFilters filters={filters} acrossHandles={acrossHandles} onChange={setFilter} />
      <table>
        <thead>
          <tr>
            <th>Post</th>
            {acrossHandles && <><th>Handle</th><th>Platform</th></>}
            <th>Published</th>
            <th>Post Type</th>
            <th>State</th>
            {METRICS.map(([, label]) => <th key={label}>{label}</th>)}
          </tr>
        </thead>
        <tbody>
          {posts.map((post) => (
            <tr key={post.id} aria-selected={post.id === openPostId}>
              <td>
                <button type="button" className="link" onClick={() => setOpenPostId(post.id)}>
                  {post.title ?? post.platformPostId}
                </button>
              </td>
              {acrossHandles && <><td>{post.handleName}</td><td>{post.platformName}</td></>}
              <td>{shown(post.publishedAt)}</td>
              <td>{post.postType.toLowerCase()}</td>
              <td>{stateOf(post)}</td>
              {METRICS.map(([field, label]) => <td key={label}>{shown(post.latestMetrics?.[field])}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
      {!error && posts.length === 0 && <p>No Posts match.</p>}
      <nav aria-label="Pages" className="pages">
        <button type="button" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous page</button>
        <button type="button" disabled={posts.length < PAGE_SIZE} onClick={() => setPage(page + 1)}>Next page</button>
      </nav>
      {openPostId !== null && (
        <PostSidePanel
          key={openPostId}
          postId={openPostId}
          canSeeRawPayload={canSeeRawPayloads}
          onClose={() => setOpenPostId(null)}
        />
      )}
    </div>
  )
}

interface PostFiltersProps {
  filters: Filters
  acrossHandles: boolean
  onChange: (name: FilterName, value: string) => void
}

function PostFilters({ filters, acrossHandles, onChange }: PostFiltersProps) {
  const [brands, setBrands] = useState<{ id: number; name: string }[]>([])
  const [platforms, setPlatforms] = useState<{ key: string; name: string }[]>([])

  useEffect(() => {
    if (!acrossHandles) return
    getJson<{ id: number; name: string }[]>('/api/brands').then((body) => { if (body) setBrands(body) }).catch(() => setBrands([]))
    getJson<{ key: string; name: string }[]>('/api/platforms').then((body) => { if (body) setPlatforms(body) }).catch(() => setPlatforms([]))
  }, [acrossHandles])

  const select = (name: FilterName, label: string, options: Option[], anyLabel?: string) => (
    <label>
      {label}
      <select value={filters[name] || (anyLabel ? '' : options[0][0])} onChange={(event) => onChange(name, event.target.value)}>
        {anyLabel && <option value="">{anyLabel}</option>}
        {options.map(([value, text]) => <option key={value} value={value}>{text}</option>)}
      </select>
    </label>
  )

  return (
    <fieldset className="filters">
      <legend>Filters</legend>
      {acrossHandles && select('brandId', 'Brand', brands.map((brand) => [String(brand.id), brand.name]), 'Any Brand')}
      {acrossHandles && select('platform', 'Platform', platforms.map((platform) => [platform.key, platform.name]),
        'Any Platform')}
      {select('postType', 'Post Type', POST_TYPES.map((type) => [type, type.toLowerCase()]), 'Any type')}
      {select('state', 'State', Object.entries(POST_STATE_LABELS), 'Any state')}
      <label>
        Published from
        <input type="date" value={filters.publishedFrom} max={filters.publishedTo || undefined}
          onChange={(event) => onChange('publishedFrom', event.target.value)} />
      </label>
      <label>
        Published to
        <input type="date" value={filters.publishedTo} min={filters.publishedFrom || undefined}
          onChange={(event) => onChange('publishedTo', event.target.value)} />
      </label>
      {select('sort', 'Sort', SORTS)}
    </fieldset>
  )
}

function postsUrl(handleId: string | number | undefined, filters: Filters, page: number): string {
  const query = new URLSearchParams()
  for (const [name, value] of Object.entries(filters)) {
    if (value !== '' && !(name === 'sort' && value === DEFAULT_SORT)) query.append(name, value)
  }
  if (page > 0) query.append('page', String(page))
  const path = handleId ? `/api/handles/${handleId}/posts` : '/api/posts'
  const text = query.toString()
  return text ? `${path}?${text}` : path
}
