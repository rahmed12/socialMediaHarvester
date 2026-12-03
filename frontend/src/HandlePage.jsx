import { useCallback, useEffect, useState } from 'react'
import { getJson, send } from './api.js'

const RUN_STATUS_LABELS = {
  QUEUED: 'Queued', RUNNING: 'Running', COMPLETED: 'Completed', PARTIAL: 'Partial', FAILED: 'Failed',
}
const RUN_KIND_LABELS = { SCHEDULED: 'Scheduled', MANUAL: 'Manual' }
const METRICS = [
  ['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares'],
]
const TABS = ['Runs', 'Posts']

// A value the Platform didn't give is shown as a dash, never as 0.
const NOT_GIVEN = '—'

function shown(value) {
  return value === null || value === undefined ? NOT_GIVEN : String(value)
}

// One Handle, with its Runs and Posts tabs. Operators and Admins (canStartRuns) start a Manual Run.
export default function HandlePage({ handleId, canStartRuns }) {
  const [handle, setHandle] = useState(null)
  const [runs, setRuns] = useState([])
  const [posts, setPosts] = useState([])
  const [tab, setTab] = useState('Runs')
  const [running, setRunning] = useState(false)
  const [error, setError] = useState(null)

  const load = useCallback(() => Promise.all([
    getJson(`/api/handles/${handleId}`).then((body) => { if (body) setHandle(body) }),
    getJson(`/api/handles/${handleId}/runs`).then((body) => { if (body) setRuns(body) }),
    getJson(`/api/handles/${handleId}/posts`).then((body) => { if (body) setPosts(body) }),
  ]), [handleId])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  // The server answers once the run has ended.
  const startManualRun = () => {
    setError(null)
    setRunning(true)
    send('POST', `/api/handles/${handleId}/runs`)
      .then(load)
      .catch((failure) => setError(failure.message))
      .finally(() => setRunning(false))
  }

  return (
    <section aria-labelledby="handle-heading">
      <h1 id="handle-heading">{handle ? handle.name : 'Handle'}</h1>
      {handle && (
        <p>
          {handle.platformName} Handle of <a href={`/brands/${handle.brandId}`}>{handle.brandName}</a>
        </p>
      )}
      {error && <p role="alert" className="error">{error}</p>}
      {canStartRuns && (
        <button type="button" onClick={startManualRun} disabled={running}>
          {running ? 'Collecting…' : 'Start Manual Run'}
        </button>
      )}
      <div role="tablist" aria-label="Handle tabs">
        {TABS.map((name) => (
          <button key={name} type="button" role="tab" aria-selected={tab === name} onClick={() => setTab(name)}>
            {name}
          </button>
        ))}
      </div>
      <div role="tabpanel" aria-label={tab}>
        {tab === 'Runs' ? <RunsTable runs={runs} /> : <PostsTable posts={posts} />}
      </div>
    </section>
  )
}

function RunsTable({ runs }) {
  return (
    <table>
      <thead>
        <tr>
          <th>Started</th>
          <th>Ended</th>
          <th>Kind</th>
          <th>Status</th>
          <th>Cost</th>
          <th>Collected</th>
        </tr>
      </thead>
      <tbody>
        {runs.map((run) => (
          <tr key={run.id}>
            <td>{run.startedAt}</td>
            <td>{shown(run.endedAt)}</td>
            <td>{RUN_KIND_LABELS[run.kind] ?? run.kind}</td>
            <td>{RUN_STATUS_LABELS[run.status] ?? run.status}</td>
            <td>{shown(run.cost)}</td>
            <td>{`${shown(run.postsCollected)} Posts, ${shown(run.followers)} followers`}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function PostsTable({ posts }) {
  return (
    <table>
      <thead>
        <tr>
          <th>Post</th>
          <th>Published</th>
          <th>Post Type</th>
          {METRICS.map(([, label]) => <th key={label}>{label}</th>)}
        </tr>
      </thead>
      <tbody>
        {posts.map((post) => (
          <tr key={post.id}>
            <td>
              {post.permalink
                ? <a href={post.permalink} target="_blank" rel="noreferrer">{post.title ?? post.platformPostId}</a>
                : post.title ?? post.platformPostId}
            </td>
            <td>{shown(post.publishedAt)}</td>
            <td>{post.postType.toLowerCase()}</td>
            {METRICS.map(([field, label]) => <td key={label}>{shown(post.latestMetrics?.[field])}</td>)}
          </tr>
        ))}
      </tbody>
    </table>
  )
}
