// Words shared by the Handle's Runs tab and the Collection Runs screen.

export const RUN_STATUS_LABELS: Record<string, string> = {
  QUEUED: 'Queued', RUNNING: 'Running', COMPLETED: 'Completed', PARTIAL: 'Partial', FAILED: 'Failed',
}
export const RUN_KIND_LABELS: Record<string, string> = { SCHEDULED: 'Scheduled', MANUAL: 'Manual', RETENTION_REFRESH: 'Retention Refresh' }

// The days a run reads, marked when a Tracking Window Override set them.
export function windowOf(run: { trackingWindowDays: number; overrideDays?: number | null }): string {
  return run.overrideDays ? `${run.trackingWindowDays} days (Override)` : `${run.trackingWindowDays} days`
}
