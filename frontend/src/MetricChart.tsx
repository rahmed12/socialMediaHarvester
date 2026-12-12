import { DATA_LABELS } from './posts.ts'
import { useState } from './ui/index.ts'

const CHART_METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares']] as const
type ChartMetric = (typeof CHART_METRICS)[number][0]
const WIDTH = 320
const HEIGHT = 140
const PADDING = 8
const LINE_CLASSES: Record<string, string> = { PUBLIC: 'public', PRIVATE: 'private' }

// One Metric Snapshot: what was observed at one instant, Public or Private.
export interface MetricSnapshot {
  observedAt: string
  label: string
  [metric: string]: string | number | null | undefined
}

interface Point {
  label: string
  time: number
  value: number
}

// One Post's chosen metric over time, one line per Public/Private label, never mixed. Points sit at the time
// each snapshot was observed, so no fixed interval is assumed; a value not given is left out, not drawn as 0.
export default function MetricChart({ snapshots }: { snapshots: MetricSnapshot[] }) {
  const [metric, setMetric] = useState<ChartMetric>(CHART_METRICS[0][0])
  const metricLabel = CHART_METRICS.find(([field]) => field === metric)![1]
  const points: Point[] = snapshots
    .filter((snapshot) => snapshot[metric] !== null && snapshot[metric] !== undefined)
    .map((snapshot) => ({ label: snapshot.label, time: Date.parse(snapshot.observedAt), value: Number(snapshot[metric]) }))
  const lines = Object.keys(DATA_LABELS)
    .map((label) => ({ label, points: points.filter((point) => point.label === label) }))
    .filter((line) => line.points.length > 0)

  return (
    <figure className="metric-chart">
      <label>
        Chart metric
        <select value={metric} onChange={(event) => setMetric(event.target.value as ChartMetric)}>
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

function toXy(point: Point, all: Point[]): [number, number] {
  const times = all.map((each) => each.time)
  const values = all.map((each) => each.value)
  const x = scale(point.time, Math.min(...times), Math.max(...times), PADDING, WIDTH - PADDING)
  const y = scale(point.value, Math.min(...values), Math.max(...values), HEIGHT - PADDING, PADDING)
  return [x, y]
}

// A single value (or all equal) sits in the middle.
function scale(value: number, low: number, high: number, from: number, to: number): number {
  if (high === low) return (from + to) / 2
  return from + ((value - low) / (high - low)) * (to - from)
}
