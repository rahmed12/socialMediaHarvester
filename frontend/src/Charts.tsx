import { getJson } from './api.ts'
import { useEffect, useState } from './ui/index.ts'

// Charts show only what was observed: no totals across Platforms, no growth figures or other derived metrics.
const HANDLE_METRICS = [
  ['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments'], ['shares', 'Shares'], ['saves', 'Saves'],
  ['reach', 'Reach'], ['watchTimeSeconds', 'Watch time (seconds)'],
] as const
const BRAND_METRICS = [['views', 'Views'], ['likes', 'Likes'], ['comments', 'Comments']] as const
type BrandMetric = (typeof BRAND_METRICS)[number][0]
const NOT_GIVEN = '—'
const WIDTH = 600
const HEIGHT = 200
const PAD = 8
// The same colours, in the same order, as the .series-N classes in app.css.
const COLOURS = ['#2563eb', '#dc2626', '#16a34a', '#d97706', '#7c3aed', '#0891b2', '#db2777', '#4b5563']

type Value = number | string | null | undefined
type Source = string | null | undefined

interface HandleDay {
  day: string
  sources?: Record<string, Source> | null
  [metric: string]: Value | Record<string, Source> | null | undefined
}

interface HandleChartsBody {
  metrics: HandleDay[]
  followers: { observedAt: string; followers: number | null }[]
}

interface BrandChartHandle {
  name: string
  views: Value[]
  likes: Value[]
  comments: Value[]
  sources?: Partial<Record<BrandMetric, Source[]>> | null
}

interface BrandChart {
  platformKey: string
  platformName: string
  days: string[]
  handles: BrandChartHandle[]
}

function shown(value: Value): string {
  return value === null || value === undefined ? NOT_GIVEN : String(value)
}

function given<T>(value: T | null | undefined): value is T {
  return value !== null && value !== undefined
}

const SOURCE_NAMES: Record<string, string> = { PUBLIC: 'Public', PRIVATE: 'Private', MIXED: 'Mixed Public and Private' }

// Where a line's source changes between Public and Private Data: the index of each value whose source differs
// from the last given one before it. Values not given neither start nor end a source.
function sourceSwitches(sources: Source[] | undefined): number[] {
  const switches: number[] = []
  let last: string | null = null
  ;(sources || []).forEach((source, index) => {
    if (!given(source)) return
    if (last !== null && source !== last) switches.push(index)
    last = source
  })
  return switches
}

function SwitchNotes({ label, sources, xLabels }: { label: string; sources: Source[] | undefined; xLabels: string[] }) {
  const switches = sourceSwitches(sources)
  if (switches.length === 0) return null
  return (
    <ul aria-label={`${label} source switches`} className="source-switches">
      {switches.map((index) => (
        <li key={index}>{label}: {SOURCE_NAMES[sources![index]!]} Data from {xLabels[index]}</li>
      ))}
    </ul>
  )
}

// A Handle's Charts tab: one chart per metric its Platform gives, summed over its Posts per day, and the
// follower or subscriber counts from its Handle Snapshots. Each Post's value is Private Data when there is some,
// otherwise Public Data, with a marker where the source switches.
export function HandleCharts({ handleId }: { handleId: string | number }) {
  const [charts, setCharts] = useState<HandleChartsBody | null>(null)
  const [error, setError] = useState<string | null>(null)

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
          xPositions={days.map((_, index) => index)} values={charts.metrics.map((day) => day[field] as Value)}
          sources={charts.metrics.map((day) => day.sources?.[field])} />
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
export function BrandCharts({ brandId }: { brandId: string | number }) {
  const [charts, setCharts] = useState<BrandChart[] | null>(null)
  const [metric, setMetric] = useState<BrandMetric>('views')
  const [error, setError] = useState<string | null>(null)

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
        <select value={metric} onChange={(event) => setMetric(event.target.value as BrandMetric)}>
          {BRAND_METRICS.map(([field, label]) => <option key={field} value={field}>{label}</option>)}
        </select>
      </label>
      {charts.length === 0 && <p>No Handles yet.</p>}
      {charts.map((chart) => (
        <StackedChart key={chart.platformKey}
          title={`${chart.platformName}: ${BRAND_METRICS.find(([field]) => field === metric)![1]}`}
          days={chart.days}
          series={chart.handles.map((handle) => ({
            name: handle.name, values: handle[metric], sources: handle.sources?.[metric],
          }))} />
      ))}
    </>
  )
}

interface LineChartProps {
  title: string
  xLabels: string[]
  xPositions: number[]
  values: Value[]
  sources?: Source[]
}

// One line over x positions (days, or the instants of snapshots, however far apart). A value not given leaves a gap.
// With sources, a dashed marker stands where the line switches between Public and Private Data, and the values
// table names each value's source.
function LineChart({ title, xLabels, xPositions, values, sources }: LineChartProps) {
  const numbers = values.filter(given).map(Number)
  const scaleX = scale(Math.min(...xPositions), Math.max(...xPositions), PAD, WIDTH - PAD)
  const scaleY = scale(Math.min(0, ...numbers), Math.max(...numbers, 1), HEIGHT - PAD, PAD)
  const segments: string[][] = []
  let current: string[] = []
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
        {sourceSwitches(sources).map((index) => (
          <SwitchMarker key={index} x={scaleX(xPositions[index])} />
        ))}
      </svg>
      <SwitchNotes label={title} sources={sources} xLabels={xLabels} />
      <details>
        <summary>Values</summary>
        <table>
          <tbody>
            {xLabels.map((label, index) => (
              <tr key={label}>
                <th scope="row">{label}</th>
                <td>{shown(values[index])}</td>
                {sources && <td>{SOURCE_NAMES[sources[index] ?? ''] || ''}</td>}
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </figure>
  )
}

function SwitchMarker({ x }: { x: number }) {
  return <line x1={x} x2={x} y1={PAD} y2={HEIGHT - PAD} stroke="#6b7280" strokeDasharray="4 4" />
}

interface Series {
  name: string
  values: Value[]
  sources: Source[] | undefined
}

// Handles stacked over the same days; a value not given adds nothing to the stack and shows as a dash in the table.
// Where a Handle's values switch between Public and Private Data, a dashed marker and a note say so.
function StackedChart({ title, days, series }: { title: string; days: string[]; series: Series[] }) {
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
        {series.flatMap((handle) => sourceSwitches(handle.sources).map((index) => (
          <SwitchMarker key={`${handle.name} ${index}`} x={scaleX(index)} />
        )))}
      </svg>
      {series.map((handle) => (
        <SwitchNotes key={handle.name} label={handle.name} sources={handle.sources} xLabels={days} />
      ))}
      <table>
        <thead>
          <tr>
            <th>Day</th>
            {series.map((handle, index) => (
              <th key={handle.name} className={`series-${index % COLOURS.length}`}>{handle.name}</th>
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

function scale(fromLow: number, fromHigh: number, toLow: number, toHigh: number): (value: number) => number {
  const span = fromHigh - fromLow
  return (value) => (span === 0 ? (toLow + toHigh) / 2 : toLow + ((value - fromLow) / span) * (toHigh - toLow))
}
