import { getJson } from './api.ts'
import MetricChart, { type MetricSnapshot } from './MetricChart.tsx'
import { DATA_LABELS, shown, stateOf } from './posts.ts'
import { useEffect, useState } from './ui/index.ts'
import { Link } from './ui/router.tsx'
import { handlePath } from './paths.ts'

const SNAPSHOT_METRICS = [
  ['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares'], ['saves', 'Saves'],
  ['reach', 'Reach'], ['watchTimeSeconds', 'Watch time (s)'], ['averageViewDurationSeconds', 'Avg. view (s)'],
] as const

interface PostDetail {
  title?: string | null
  platformPostId: string
  postType: string
  nativeType?: string | null
  state: string
  unavailableAt?: string | null
  publishedAt?: string | null
  handleId: number
  handleName: string
  brandName: string
  permalink?: string | null
  platformName: string
  metricSnapshots: MetricSnapshot[]
}

interface RawPayloadBody {
  label: string
  endpoint: string
  apiVersion: string
  fetchedAt: string
  content: unknown
}

interface PostSidePanelProps {
  postId: number
  canSeeRawPayload: boolean
  onClose: () => void
}

// One Post beside the list it was opened from: Post Type with the Platform's own label, state, link to the
// Platform, a chart of its metrics and every Metric Snapshot. Admins (canSeeRawPayload) also see its latest
// Raw Payload; the server refuses it to other roles.
export default function PostSidePanel({ postId, canSeeRawPayload, onClose }: PostSidePanelProps) {
  const [post, setPost] = useState<PostDetail | null>(null)
  const [rawPayload, setRawPayload] = useState<RawPayloadBody | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let cancelled = false
    getJson<PostDetail>(`/api/posts/${postId}`)
      .then((body) => { if (!cancelled && body) setPost(body) })
      .catch((failure) => { if (!cancelled) setError(failure.message) })
    if (canSeeRawPayload) {
      getJson<RawPayloadBody>(`/api/posts/${postId}/raw-payload`)
        .then((body) => { if (!cancelled && body) setRawPayload(body) })
        .catch((failure) => { if (!cancelled) setError(failure.message) })
    }
    return () => { cancelled = true }
  }, [postId, canSeeRawPayload])

  const title = post ? post.title ?? post.platformPostId : 'Post'
  return (
    <aside className="side-panel" aria-labelledby="post-panel-heading">
      <button type="button" className="close" onClick={onClose}>Close</button>
      <h2 id="post-panel-heading">{title}</h2>
      {error && <p role="alert" className="error">{error}</p>}
      {post && (
        <>
          <dl>
            <dt>Post Type</dt>
            <dd>{post.postType.toLowerCase()}{post.nativeType && ` (${post.nativeType})`}</dd>
            <dt>State</dt>
            <dd>{stateOf(post)}</dd>
            <dt>Published</dt>
            <dd>{shown(post.publishedAt)}</dd>
            <dt>Handle</dt>
            <dd><Link to={handlePath(post.handleId)}>{post.handleName}</Link> ({post.brandName})</dd>
          </dl>
          {post.permalink && (
            <p><a href={post.permalink} target="_blank" rel="noreferrer">Open on {post.platformName}</a></p>
          )}
          <MetricChart snapshots={post.metricSnapshots} />
          <SnapshotTable snapshots={post.metricSnapshots} />
        </>
      )}
      {rawPayload && <RawPayload payload={rawPayload} />}
    </aside>
  )
}

function SnapshotTable({ snapshots }: { snapshots: MetricSnapshot[] }) {
  return (
    <table aria-label="Metric Snapshots">
      <thead>
        <tr>
          <th>Observed</th>
          <th>Data</th>
          {SNAPSHOT_METRICS.map(([, label]) => <th key={label}>{label}</th>)}
        </tr>
      </thead>
      <tbody>
        {snapshots.map((snapshot) => (
          <tr key={`${snapshot.observedAt}-${snapshot.label}`}>
            <td>{snapshot.observedAt}</td>
            <td>{DATA_LABELS[snapshot.label] ?? snapshot.label}</td>
            {SNAPSHOT_METRICS.map(([field, label]) => <td key={label}>{shown(snapshot[field])}</td>)}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function RawPayload({ payload }: { payload: RawPayloadBody }) {
  return (
    <section aria-labelledby="raw-payload-heading">
      <h3 id="raw-payload-heading">Latest Raw Payload</h3>
      <p>
        {`${DATA_LABELS[payload.label] ?? payload.label}, ${payload.endpoint} ${payload.apiVersion}, fetched `}
        {payload.fetchedAt}
      </p>
      <pre className="raw-payload">{JSON.stringify(payload.content, null, 2)}</pre>
    </section>
  )
}
