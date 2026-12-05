import { useState } from 'react'
import { DATA_LABELS } from './posts.js'

const CHART_METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares']]
const WIDTH = 320
const HEIGHT = 140
const PADDING = 8
const LINE_CLASSES = { PUBLIC: 'public', PRIVATE: 'private' }

// One Post's chosen metric over time, one line per Public/Private label, never mixed. Points sit at the time
// each snapshot was observed, so no fixed interval is assumed; a value not given is left out, not drawn as 0.
export default function MetricChart({ snapshots }) {
  const [metric, setMetric] = useState(CHART_METRICS[0][0])
  const metricLabel = CHART_METRICS.find(([field]) => field === metric)[1]
  const points = snapshots
    .filter((snapshot) => snapshot[metric] !== null && snapshot[metric] !== undefined)
    .map((snapshot) => ({ label: snapshot.label, time: Date.parse(snapshot.observedAt), value: Number(snapshot[metric]) }))
  const lines = Object.keys(DATA_LABELS)
    .map((label) => ({ label, points: points.filter((point) => point.label === label) }))
    .filter((line) => line.points.length > 0)

  return (
    <figure className="metric-chart">
      <label>
        Chart metric
        <select value={metric} onChange={(event) => setMetric(event.target.value)}>
          {CHART_METRICS.map(([field, label]) => <option key={field} value={field}>{label}</option>)}
        </select>
      </label>
      <svg role="img" aria-label={`${metricLabel} over time`} width={WIDTH} height={HEIGHT}
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}>
        {lines.map((line) => (
          <polyline key={line.label} className={LINE_CLASSES[line.label]} fill="none"
            points={line.points.map((point) => toXy(point, points).join(',')).join(' ')} />
        ))}
        {points.map((point) => {
          const [x, y] = toXy(point, points)
          return <circle key={`${point.label}-${point.time}`} className={LINE_CLASSES[point.label]} r="3" cx={x} cy={y} />
        })}
      </svg>
      <figcaption>
        {points.length === 0
          ? `${metricLabel}: not given in any Metric Snapshot`
          : lines.map((line) => DATA_LABELS[line.label]).join(' and ')}
      </figcaption>
    </figure>
  )
}

function toXy(point, all) {
  const times = all.map((each) => each.time)
  const values = all.map((each) => each.value)
  const x = scale(point.time, Math.min(...times), Math.max(...times), PADDING, WIDTH - PADDING)
  const y = scale(point.value, Math.min(...values), Math.max(...values), HEIGHT - PADDING, PADDING)
  return [x, y]
}

// A single value (or all equal) sits in the middle.
function scale(value, low, high, from, to) {
  if (high === low) return (from + to) / 2
  return from + ((value - low) / (high - low)) * (to - from)
}
