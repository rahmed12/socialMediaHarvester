import { useEffect, useState } from 'react'
import { getJson } from './api.js'

// Charts show only what was observed: no totals across Platforms, no growth figures or other derived metrics.
const HANDLE_METRICS = [
  ['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares'], ['saves', 'Saves'],
  ['reach', 'Reach'], ['watchTimeSeconds', 'Watch time (seconds)'],
]
const BRAND_METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments']]
const NOT_GIVEN = '—'
const WIDTH = 600
const HEIGHT = 200
const PAD = 8
const COLOURS = ['#2563eb', '#dc2626', '#16a34a', '#d97706', '#7c3aed', '#0891b2', '#db2777', '#4b5563']

function shown(value) {
  return value === null || value === undefined ? NOT_GIVEN : String(value)
}

function given(value) {
  return value !== null && value !== undefined
}

// A Handle's Charts tab: one chart per metric its Platform gives, summed over its Posts per day, and the
// follower or subscriber counts from its Handle Snapshots.
export function HandleCharts({ handleId }) {
  const [charts, setCharts] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    getJson(`/api/handles/${handleId}/charts`)
      .then((body) => { if (body) setCharts(body) })
      .catch((failure) => setError(failure.message))
  }, [handleId])

  if (error) return <p role="alert" className="error">{error}</p>
  if (!charts) return <p>Loading charts…</p>
  if (charts.metrics.length === 0 && charts.followers.length === 0) return <p>No snapshots yet.</p>

  const days = charts.metrics.map((day) => day.day)
  const metricsGiven = HANDLE_METRICS.filter(([field]) => charts.metrics.some((day) => given(day[field])))
  return (
    <>
      {metricsGiven.map(([field, label]) => (
        <LineChart key={field} title={label} xLabels={days}
          xPositions={days.map((_, index) => index)} values={charts.metrics.map((day) => day[field])} />
      ))}
      {charts.followers.length > 0 && (
        <LineChart title="Followers" xLabels={charts.followers.map((point) => point.observedAt)}
          xPositions={charts.followers.map((point) => Date.parse(point.observedAt))}
          values={charts.followers.map((point) => point.followers)} />
      )}
    </>
  )
}

// A Brand's Charts tab: one chart per Platform with its Handles stacked, for the picked metric.
export function BrandCharts({ brandId }) {
  const [charts, setCharts] = useState(null)
  const [metric, setMetric] = useState('views')
  const [error, setError] = useState(null)

  useEffect(() => {
    getJson(`/api/brands/${brandId}/charts`)
      .then((body) => { if (body) setCharts(body) })
      .catch((failure) => setError(failure.message))
  }, [brandId])

  if (error) return <p role="alert" className="error">{error}</p>
  if (!charts) return <p>Loading charts…</p>
  return (
    <>
      <label>
        Metric
        <select value={metric} onChange={(event) => setMetric(event.target.value)}>
          {BRAND_METRICS.map(([field, label]) => <option key={field} value={field}>{label}</option>)}
        </select>
      </label>
      {charts.length === 0 && <p>No Handles yet.</p>}
      {charts.map((chart) => (
        <StackedChart key={chart.platformKey}
          title={`${chart.platformName}: ${BRAND_METRICS.find(([field]) => field === metric)[1]}`}
          days={chart.days}
          series={chart.handles.map((handle) => ({ name: handle.name, values: handle[metric] }))} />
      ))}
    </>
  )
}

// One line over x positions (days, or the instants of snapshots, however far apart). A value not given leaves a gap.
function LineChart({ title, xLabels, xPositions, values }) {
  const numbers = values.filter(given)
  const scaleX = scale(Math.min(...xPositions), Math.max(...xPositions), PAD, WIDTH - PAD)
  const scaleY = scale(Math.min(0, ...numbers), Math.max(...numbers, 1), HEIGHT - PAD, PAD)
  const segments = []
  let current = []
  values.forEach((value, index) => {
    if (given(value)) {
      current.push(`${scaleX(xPositions[index])},${scaleY(Number(value))}`)
    }
    else if (current.length > 0) {
      segments.push(current)
      current = []
    }
  })
  if (current.length > 0) segments.push(current)

  return (
    <figure aria-label={title}>
      <figcaption>{title}</figcaption>
      <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} width="100%" role="img" aria-label={`${title} chart`}>
        {segments.map((points) => (
          points.length === 1
            ? <circle key={points[0]} cx={points[0].split(',')[0]} cy={points[0].split(',')[1]} r="3" fill={COLOURS[0]} />
            : <polyline key={points[0]} points={points.join(' ')} fill="none" stroke={COLOURS[0]} strokeWidth="2" />
        ))}
      </svg>
      <details>
        <summary>Values</summary>
        <table>
          <tbody>
            {xLabels.map((label, index) => (
              <tr key={label}><th scope="row">{label}</th><td>{shown(values[index])}</td></tr>
            ))}
          </tbody>
        </table>
      </details>
    </figure>
  )
}

// Handles stacked over the same days; a value not given adds nothing to the stack and shows as a dash in the table.
function StackedChart({ title, days, series }) {
  if (days.length === 0) {
    return <figure aria-label={title}><figcaption>{title}</figcaption><p>No snapshots yet.</p></figure>
  }
  const tops = days.map((_, index) => series.reduce((sum, handle) => sum + (Number(handle.values[index]) || 0), 0))
  const scaleX = scale(0, days.length - 1, PAD, WIDTH - PAD)
  const scaleY = scale(0, Math.max(...tops, 1), HEIGHT - PAD, PAD)
  const base = days.map(() => 0)
  const bands = series.map((handle) => {
    const lower = [...base]
    handle.values.forEach((value, index) => { base[index] += Number(value) || 0 })
    const upper = [...base]
    const top = upper.map((value, index) => `${scaleX(index)},${scaleY(value)}`)
    const bottom = lower.map((value, index) => `${scaleX(index)},${scaleY(value)}`).reverse()
    return [...top, ...bottom].join(' ')
  })

  return (
    <figure aria-label={title}>
      <figcaption>{title}</figcaption>
      <svg viewBox={`0 0 ${WIDTH} ${HEIGHT}`} width="100%" role="img" aria-label={`${title} chart`}>
        {bands.map((points, index) => (
          <polygon key={series[index].name} points={points} fill={COLOURS[index % COLOURS.length]} fillOpacity="0.6"
            stroke={COLOURS[index % COLOURS.length]} />
        ))}
      </svg>
      <table>
        <thead>
          <tr>
            <th>Day</th>
            {series.map((handle, index) => (
              <th key={handle.name} style={{ color: COLOURS[index % COLOURS.length] }}>{handle.name}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {days.map((day, index) => (
            <tr key={day}>
              <th scope="row">{day}</th>
              {series.map((handle) => <td key={handle.name}>{shown(handle.values[index])}</td>)}
            </tr>
          ))}
        </tbody>
      </table>
    </figure>
  )
}

function scale(fromLow, fromHigh, toLow, toHigh) {
  const span = fromHigh - fromLow
  return (value) => (span === 0 ? (toLow + toHigh) / 2 : toLow + ((value - fromLow) / span) * (toHigh - toLow))
}
