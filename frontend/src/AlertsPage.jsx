import { useCallback, useEffect, useState } from 'react'
import { getJson, send } from './api.js'

const KINDS = {
  FAILED_RUN: 'Failed run',
  STOPPED_HANDLE: 'Stopped Handle',
  STALE_HANDLE: 'Stale Handle',
  RATE_LIMIT_PRESSURE: 'Rate Limit pressure',
  PURGE_FAILED: 'Purge failed',
  PURGE_MISSED: 'Purge missed',
}

const SECTIONS = [
  { state: 'OPEN', heading: 'Open', empty: 'No open alerts.' },
  { state: 'ACKNOWLEDGED', heading: 'Acknowledged', empty: 'No acknowledged alerts.' },
  { state: 'CLOSED', heading: 'Closed', empty: 'No closed alerts.' },
]

function when(instant) {
  return instant ? new Date(instant).toLocaleString() : ''
}

// The Alerts screen (Operators and Admins): problems with collection or deletion. An alert closes on its own once its
// problem clears; until then an Operator or Admin can acknowledge it.
export default function AlertsPage() {
  const [alerts, setAlerts] = useState([])
  const [error, setError] = useState(null)

  const load = useCallback(() => getJson('/api/alerts')
    .then((body) => { if (body) setAlerts(body) })
    .catch((failure) => setError(failure.message)), [])

  useEffect(() => { load() }, [load])

  function acknowledge(alert) {
    setError(null)
    send('POST', `/api/alerts/${alert.id}/acknowledgement`)
      .then(load)
      .catch((failure) => setError(failure.message))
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

function AlertTable({ section, alerts, onAcknowledge }) {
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
                <td>{KINDS[alert.kind] ?? alert.kind}</td>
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
