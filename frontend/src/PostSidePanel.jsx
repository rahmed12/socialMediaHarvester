import { useEffect, useState } from 'react'
import { getJson } from './api.js'
import MetricChart from './MetricChart.jsx'
import { DATA_LABELS, POST_STATE_LABELS, shown } from './posts.js'

const SNAPSHOT_METRICS = [
  ['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares'], ['saves', 'Saves'],
  ['reach', 'Reach'], ['watchTimeSeconds', 'Watch time (s)'], ['averageViewDurationSeconds', 'Avg. view (s)'],
]

// One Post beside the list it was opened from: Post Type with the Platform's own label, state, link to the
// Platform, a chart of its metrics and every Metric Snapshot. Admins (canSeeRawPayload) also see its latest
// Raw Payload; the server refuses it to other roles.
export default function PostSidePanel({ postId, canSeeRawPayload, onClose }) {
  const [post, setPost] = useState(null)
  const [rawPayload, setRawPayload] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    let cancelled = false
    getJson(`/api/posts/${postId}`)
      .then((body) => { if (!cancelled && body) setPost(body) })
      .catch((failure) => { if (!cancelled) setError(failure.message) })
    if (canSeeRawPayload) {
      getJson(`/api/posts/${postId}/raw-payload`)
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
            <dd>{POST_STATE_LABELS[post.state] ?? post.state}</dd>
            <dt>Published</dt>
            <dd>{shown(post.publishedAt)}</dd>
            <dt>Handle</dt>
            <dd><a href={`/handles/${post.handleId}`}>{post.handleName}</a> ({post.brandName})</dd>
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

function SnapshotTable({ snapshots }) {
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

function RawPayload({ payload }) {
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
