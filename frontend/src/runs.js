// Words shared by the Handle's Runs tab and the Collection Runs screen.

export const RUN_STATUS_LABELS = {
  QUEUED: 'Queued', RUNNING: 'Running', COMPLETED: 'Completed', PARTIAL: 'Partial', FAILED: 'Failed',
}
export const RUN_KIND_LABELS = { SCHEDULED: 'Scheduled', MANUAL: 'Manual', RETENTION_REFRESH: 'Retention Refresh' }

// The days a run reads, marked when a Tracking Window Override set them.
export function windowOf(run) {
  return run.overrideDays ? `${run.trackingWindowDays} days (Override)` : `${run.trackingWindowDays} days`
}
