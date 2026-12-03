import { useEffect, useState } from 'react'
import { getJson } from './api.js'
import PostSidePanel from './PostSidePanel.jsx'
import { POST_STATE_LABELS, POST_TYPES, shown } from './posts.js'

const SORTS = [
  ['NEWEST', 'Newest first'], ['OLDEST', 'Oldest first'], ['MOST_VIEWS', 'Most views'], ['MOST_LIKES', 'Most likes'],
  ['MOST_COMMENTS', 'Most comments'],
]
const DEFAULT_SORT = SORTS[0][0]
const METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares']]
// The server's default page size (harvester.post-list.default-page-size): a full page may have a next one.
const PAGE_SIZE = 50
const NO_FILTERS = { brandId: '', platform: '', postType: '', state: '', publishedFrom: '', publishedTo: '', sort: '' }

// Posts with filters and sorting, and no free-text search. Given a handleId it is that Handle's Posts tab;
// without one it is the Posts screen, which adds Brand and Platform filters. A Post opens in a side panel;
// Admins (canSeeRawPayloads) also see its latest Raw Payload there.
export default function PostsBrowser({ handleId, canSeeRawPayloads = false }) {
  const acrossHandles = !handleId
  const [filters, setFilters] = useState(NO_FILTERS)
  const [page, setPage] = useState(0)
  const [posts, setPosts] = useState([])
  const [openPostId, setOpenPostId] = useState(null)
  const [error, setError] = useState(null)

  const listUrl = postsUrl(handleId, filters, page)
  useEffect(() => {
    let cancelled = false
    getJson(listUrl)
      .then((body) => { if (!cancelled && body) setPosts(body) })
      .catch((failure) => { if (!cancelled) setError(failure.message) })
    return () => { cancelled = true }
  }, [listUrl])

  const setFilter = (name, value) => {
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
              <td>{POST_STATE_LABELS[post.state] ?? post.state}</td>
              {METRICS.map(([field, label]) => <td key={label}>{shown(post.latestMetrics?.[field])}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
      {posts.length === 0 && <p>No Posts match.</p>}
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

function PostFilters({ filters, acrossHandles, onChange }) {
  const [brands, setBrands] = useState([])
  const [platforms, setPlatforms] = useState([])

  useEffect(() => {
    if (!acrossHandles) return
    getJson('/api/brands').then((body) => { if (body) setBrands(body) }).catch(() => setBrands([]))
    getJson('/api/platforms').then((body) => { if (body) setPlatforms(body) }).catch(() => setPlatforms([]))
  }, [acrossHandles])

  const select = (name, label, options, anyLabel) => (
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
        <input type="date" value={filters.publishedFrom} onChange={(event) => onChange('publishedFrom', event.target.value)} />
      </label>
      <label>
        Published to
        <input type="date" value={filters.publishedTo} onChange={(event) => onChange('publishedTo', event.target.value)} />
      </label>
      {select('sort', 'Sort', SORTS)}
    </fieldset>
  )
}

function postsUrl(handleId, filters, page) {
  const query = new URLSearchParams()
  for (const [name, value] of Object.entries(filters)) {
    if (value !== '' && !(name === 'sort' && value === DEFAULT_SORT)) query.append(name, value)
  }
  if (page > 0) query.append('page', String(page))
  const path = handleId ? `/api/handles/${handleId}/posts` : '/api/posts'
  const text = query.toString()
  return text ? `${path}?${text}` : path
}
