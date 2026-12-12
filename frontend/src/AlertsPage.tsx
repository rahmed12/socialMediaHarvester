import { getJson, send } from './api.ts'
import { useCallback, useEffect, useState } from './ui/index.ts'

const KINDS: Record<string, string> = {
  FAILED_RUN: 'Failed run',
  STOPPED_HANDLE: 'Stopped Handle',
  STALE_HANDLE: 'Stale Handle',
  RATE_LIMIT_PRESSURE: 'Rate Limit pressure',
  PURGE_FAILED: 'Purge failed',
  PURGE_MISSED: 'Purge missed',
}

interface Section {
  state: string
  heading: string
  empty: string
}

const SECTIONS: Section[] = [
  { state: 'OPEN', heading: 'Open', empty: 'No open alerts.' },
  { state: 'ACKNOWLEDGED', heading: 'Acknowledged', empty: 'No acknowledged alerts.' },
  { state: 'CLOSED', heading: 'Closed', empty: 'No closed alerts.' },
]

interface Alert {
  id: number
  kind: string
  state: string
  handleId: number | null
  handleName: string | null
  message: string
  raisedAt: string
  acknowledgedAt?: string | null
  acknowledgedBy?: string | null
  closedAt?: string | null
}

function when(instant: string | null | undefined): string {
  return instant ? new Date(instant).toLocaleString() : ''
}

// The Alerts screen (Operators and Admins): problems with collection or deletion. An alert closes on its own once its
// problem clears; until then an Operator or Admin can acknowledge it.
export default function AlertsPage() {
  const [alerts, setAlerts] = useState<Alert[]>([])
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => getJson('/api/alerts')
    .then((body: Alert[] | null) => { if (body) setAlerts(body) })
    .catch((failure: Error) => setError(failure.message)), [])

  useEffect(() => { load() }, [load])

  function acknowledge(alert: Alert) {
    setError(null)
    send('POST', `/api/alerts/${alert.id}/acknowledgement`)
      .then(load)
      .catch((failure: Error) => setError(failure.message))
  }

  return (
    <section aria-labelledby="alerts-heading">
      <h1 id="alerts-heading">Alerts</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {SECTIONS.map((section) => (
        <AlertTable
          key={section.state}
          section={section}
          alerts={alerts.filter((alert) => alert.state === section.state)}
          onAcknowledge={section.state === 'OPEN' ? acknowledge : null}
        />
      ))}
    </section>
  )
}

interface AlertTableProps {
  section: Section
  alerts: Alert[]
  onAcknowledge: ((alert: Alert) => void) | null
}

function AlertTable({ section, alerts, onAcknowledge }: AlertTableProps) {
  const headingId = `alerts-${section.state.toLowerCase()}`
  return (
    <section aria-labelledby={headingId}>
      <h2 id={headingId}>{section.heading}</h2>
      {alerts.length === 0 ? <p>{section.empty}</p> : (
        <table>
          <thead>
            <tr>
              <th>Alert</th>
              <th>Handle</th>
              <th>What happened</th>
              <th>Raised</th>
              {section.state !== 'OPEN' && <th>Acknowledged</th>}
              {section.state === 'CLOSED' && <th>Closed</th>}
              {onAcknowledge && <th>Action</th>}
            </tr>
          </thead>
          <tbody>
            {alerts.map((alert) => (
              <tr key={alert.id}>
                <td>
                  <span className={section.state === 'OPEN' ? 'chip bad' : 'chip'}>{KINDS[alert.kind] ?? alert.kind}</span>
                </td>
                <td>{alert.handleId ? <a href={`/handles/${alert.handleId}`}>{alert.handleName}</a> : ''}</td>
                <td>{alert.message}</td>
                <td>{when(alert.raisedAt)}</td>
                {section.state !== 'OPEN' && (
                  <td>{alert.acknowledgedAt ? `${when(alert.acknowledgedAt)} by ${alert.acknowledgedBy}` : ''}</td>
                )}
                {section.state === 'CLOSED' && <td>{when(alert.closedAt)}</td>}
                {onAcknowledge && (
                  <td>
                    <button type="button" onClick={() => onAcknowledge(alert)}>Acknowledge</button>
                  </td>
                )}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}
