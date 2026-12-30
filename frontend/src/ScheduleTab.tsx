import { getJson, send } from './api.ts'
import { useEffect, useState } from './ui/index.ts'

interface PushedTime {
  requested: string
  assigned: string
}

interface Schedule {
  times: string[]
  dayRule: string
  weekdays: string[] | null
  monthDays: number[] | null
  everyDays: number | null
  startDate: string | null
  trackingWindowDays: number
  nextRunAt: string | null
  longestGapHours: number
  gapLongerThanTrackingWindow: boolean
  pushedTimes?: PushedTime[] | null
}

// What the Edit Collection Schedule form sends: only the fields of the day rule picked.
interface ScheduleDraft {
  times: string[]
  dayRule: string
  weekdays?: string[]
  monthDays?: number[]
  everyDays?: number
  startDate?: string
}

const DAY_RULES: [string, string][] = [
  ['EVERY_DAY', 'Every day'],
  ['WEEKDAYS', 'Certain weekdays'],
  ['MONTH_DAYS', 'Certain days of the month'],
  ['EVERY_N_DAYS', 'Every N days from a start date'],
]
const WEEKDAYS: [string, string][] = [
  ['MONDAY', 'Monday'], ['TUESDAY', 'Tuesday'], ['WEDNESDAY', 'Wednesday'], ['THURSDAY', 'Thursday'],
  ['FRIDAY', 'Friday'], ['SATURDAY', 'Saturday'], ['SUNDAY', 'Sunday'],
]
const WEEKDAY_NAMES: Record<string, string> = Object.fromEntries(WEEKDAYS)

// The words for a saved day rule, such as "Mondays and Fridays".
export function describeDayRule(schedule: Schedule): string {
  switch (schedule.dayRule) {
    case 'WEEKDAYS':
      return `On ${(schedule.weekdays ?? []).map((day) => `${WEEKDAY_NAMES[day]}s`).join(', ')}`
    case 'MONTH_DAYS':
      return `On day ${(schedule.monthDays ?? []).join(', ')} of each month`
    case 'EVERY_N_DAYS':
      return `Every ${schedule.everyDays} days from ${schedule.startDate}`
    default:
      return 'Every day'
  }
}

function gapWarning(schedule: Schedule): string {
  const days = Math.round((schedule.longestGapHours / 24) * 10) / 10
  return `The longest gap between runs (${days} days) is longer than the Tracking Window `
    + `(${schedule.trackingWindowDays} days): Posts published early in the gap will be missed.`
}

// The UTC times come from slot staggering (ADR 0008), so a time an Admin enters moves to the first slot with
// room and can't be pinned.
export default function ScheduleTab({ handleId, canChange }: { handleId: string | number; canChange: boolean }) {
  const [schedule, setSchedule] = useState<Schedule | null>(null)
  const [error, setError] = useState<string | null>(null)
  // Interim guard against an older save's answer, until the shared loading hook of #117 replaces it.
  const [saves] = useState(() => ({ latestSent: 0, latestShown: 0 }))

  useEffect(() => {
    getJson<Schedule>(`/api/handles/${handleId}/schedule`)
      .then((body) => { if (body) setSchedule(body) })
      .catch((failure: Error) => setError(failure.message))
  }, [handleId])

  const saveAndShow = (path: string, change: unknown) => {
    setError(null)
    const saveNumber = ++saves.latestSent
    return send<Schedule>('PUT', `/api/handles/${handleId}/${path}`, change)
      .then((body) => {
        if (!body || saveNumber < saves.latestShown) return
        saves.latestShown = saveNumber
        setSchedule(body)
      })
      .catch((failure: Error) => setError(failure.message))
  }

  const saveSchedule = (draft: ScheduleDraft) => saveAndShow('schedule', draft)
  const saveTrackingWindow = (days: number) => saveAndShow('tracking-window', { days })

  return (
    <>
      {error && <p role="alert" className="error">{error}</p>}
      {schedule && (
        <dl>
          <dt>Assigned times (UTC)</dt>
          <dd>{schedule.times.join(', ')}</dd>
          <dt>Days</dt>
          <dd>{describeDayRule(schedule)}</dd>
          <dt>Tracking Window</dt>
          <dd>{`${schedule.trackingWindowDays} days`}</dd>
          <dt>Next run</dt>
          <dd>{schedule.nextRunAt ? new Date(schedule.nextRunAt).toUTCString() : 'None: the Handle gets no scheduled runs'}</dd>
        </dl>
      )}
      {schedule?.pushedTimes && schedule.pushedTimes.length > 0 && (
        <p role="status" className="notice">
          {schedule.pushedTimes.map((push) => `${push.requested} was moved to ${push.assigned}: its slot had no room `
            + 'for this Handle\'s expected cost.').join(' ')}
        </p>
      )}
      {schedule?.gapLongerThanTrackingWindow && <p role="note" className="notice">{gapWarning(schedule)}</p>}
      {schedule && canChange && <ScheduleForm key={JSON.stringify(schedule)} schedule={schedule} onSave={saveSchedule} />}
      {schedule && canChange && (
        <TrackingWindowForm key={schedule.trackingWindowDays} days={schedule.trackingWindowDays} onSave={saveTrackingWindow} />
      )}
    </>
  )
}

function ScheduleForm({ schedule, onSave }: { schedule: Schedule; onSave: (draft: ScheduleDraft) => Promise<void> }) {
  const [times, setTimes] = useState(schedule.times.join(', '))
  const [dayRule, setDayRule] = useState(schedule.dayRule)
  const [weekdays, setWeekdays] = useState<string[]>(schedule.weekdays ?? [])
  const [monthDays, setMonthDays] = useState((schedule.monthDays ?? []).join(', '))
  const [everyDays, setEveryDays] = useState<string | number>(schedule.everyDays ?? 2)
  const [startDate, setStartDate] = useState(schedule.startDate ?? '')
  const [saving, setSaving] = useState(false)

  const toggleWeekday = (day: string) => setWeekdays((current) => (current.includes(day)
    ? current.filter((picked) => picked !== day)
    : [...current, day]))

  const submit = (event: Event) => {
    event.preventDefault()
    setSaving(true)
    const draft: ScheduleDraft = { times: listOf(times), dayRule }
    if (dayRule === 'WEEKDAYS') draft.weekdays = weekdays
    if (dayRule === 'MONTH_DAYS') draft.monthDays = listOf(monthDays).map(Number)
    if (dayRule === 'EVERY_N_DAYS') Object.assign(draft, { everyDays: Number(everyDays), startDate })
    onSave(draft).finally(() => setSaving(false))
  }

  return (
    <form onSubmit={submit} aria-label="Edit Collection Schedule">
      <label>
        Times (UTC, HH:mm, comma-separated; each moves to the first slot with room)
        <input value={times} onChange={(event) => setTimes(event.target.value)} />
      </label>
      <label>
        Day rule
        <select value={dayRule} onChange={(event) => setDayRule(event.target.value)}>
          {DAY_RULES.map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      {dayRule === 'WEEKDAYS' && (
        <fieldset>
          <legend>Weekdays</legend>
          {WEEKDAYS.map(([value, label]) => (
            <label key={value}>
              <input type="checkbox" checked={weekdays.includes(value)} onChange={() => toggleWeekday(value)} />
              {label}
            </label>
          ))}
        </fieldset>
      )}
      {dayRule === 'MONTH_DAYS' && (
        <label>
          Days of the month (comma-separated)
          <input value={monthDays} onChange={(event) => setMonthDays(event.target.value)} />
        </label>
      )}
      {dayRule === 'EVERY_N_DAYS' && (
        <>
          <label>
            Every N days
            <input type="number" min="1" value={everyDays} onChange={(event) => setEveryDays(event.target.value)} />
          </label>
          <label>
            Start date
            <input type="date" value={startDate} onChange={(event) => setStartDate(event.target.value)} />
          </label>
        </>
      )}
      <button type="submit" className="primary" disabled={saving}>Save schedule</button>
    </form>
  )
}

function TrackingWindowForm({ days, onSave }: { days: number; onSave: (days: number) => Promise<void> }) {
  const [draft, setDraft] = useState<string | number>(days)
  const [saving, setSaving] = useState(false)

  const submit = (event: Event) => {
    event.preventDefault()
    setSaving(true)
    onSave(Number(draft)).finally(() => setSaving(false))
  }

  return (
    <form onSubmit={submit} aria-label="Edit Tracking Window">
      <label>
        Tracking Window in days
        <input type="number" min="1" value={draft} onChange={(event) => setDraft(event.target.value)} />
      </label>
      <button type="submit" disabled={saving}>Save Tracking Window</button>
    </form>
  )
}

function listOf(text: string): string[] {
  return text.split(',').map((item) => item.trim()).filter((item) => item !== '')
}
