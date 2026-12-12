import { getJson } from './api.ts'
import { useEffect, useState } from './ui/index.ts'

interface DataDeletionStatus {
  confirmationCode: string
  requestedAt: string
  completedAt: string | null
}

// "2026-01-02T03:00:59Z" as "2026-01-02 03:00 UTC", the same for every reader wherever they are.
function utc(instant: string): string {
  const iso = new Date(instant).toISOString()
  return `${iso.slice(0, 10)} ${iso.slice(11, 16)} UTC`
}

function statusOf(request: DataDeletionStatus): string {
  return request.completedAt
    ? `Completed on ${utc(request.completedAt)}: the data we received under your authorizations has been deleted.`
    : 'Waiting for the next daily purge, which deletes the data within a day.'
}

// The status page of a Meta Data Deletion Request, the address Meta was answered with: public, found by the
// confirmation code alone, and showing only whether the deletion is waiting or done.
export default function DataDeletionStatusPage({ confirmationCode }: { confirmationCode: string }) {
  const [request, setRequest] = useState<DataDeletionStatus | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    getJson(`/api/data-deletion/${encodeURIComponent(confirmationCode)}`)
      .then((body: DataDeletionStatus | null) => { if (body) setRequest(body) })
      .catch((failure: Error) => setError(failure.message))
  }, [confirmationCode])

  return (
    <main className="public">
      <section className="card" aria-labelledby="data-deletion-heading">
        <h1 id="data-deletion-heading">Data deletion request</h1>
        {error && <p role="alert" className="error">{error}</p>}
        {request && (
          <dl>
            <dt>Confirmation code</dt>
            <dd>{request.confirmationCode}</dd>
            <dt>Requested</dt>
            <dd>{utc(request.requestedAt)}</dd>
            <dt>Status</dt>
            <dd role="status">{statusOf(request)}</dd>
          </dl>
        )}
      </section>
    </main>
  )
}
