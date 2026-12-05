import { useEffect, useState } from 'react'
import { getJson, send } from './api.js'

const DAY_RULES = [
  ['EVERY_DAY', 'Every day'],
  ['WEEKDAYS', 'Certain weekdays'],
  ['MONTH_DAYS', 'Certain days of the month'],
  ['EVERY_N_DAYS', 'Every N days from a start date'],
]
const WEEKDAYS = [
  ['MONDAY', 'Monday'], ['TUESDAY', 'Tuesday'], ['WEDNESDAY', 'Wednesday'], ['THURSDAY', 'Thursday'],
  ['FRIDAY', 'Friday'], ['SATURDAY', 'Saturday'], ['SUNDAY', 'Sunday'],
]
const WEEKDAY_NAMES = Object.fromEntries(WEEKDAYS)

// The words for a saved day rule, such as "Mondays and Fridays".
export function describeDayRule(schedule) {
  switch (schedule.dayRule) {
    case 'WEEKDAYS':
      return `On ${schedule.weekdays.map((day) => `${WEEKDAY_NAMES[day]}s`).join(', ')}`
    case 'MONTH_DAYS':
      return `On day ${schedule.monthDays.join(', ')} of each month`
    case 'EVERY_N_DAYS':
      return `Every ${schedule.everyDays} days from ${schedule.startDate}`
    default:
      return 'Every day'
  }
}

function gapWarning(schedule) {
  const days = Math.round((schedule.longestGapHours / 24) * 10) / 10
  return `The longest gap between runs (${days} days) is longer than the Tracking Window `
    + `(${schedule.trackingWindowDays} days): Posts published early in the gap will be missed.`
}

// A Handle's Collection Schedule: the UTC times slot staggering assigned (ADR 0008), day rule, Tracking Window and
// next run. Admins (canChange) edit the schedule and the Handle's Tracking Window; a time entered moves to the first
// slot with room, and can't be pinned.
export default function ScheduleTab({ handleId, canChange }) {
  const [schedule, setSchedule] = useState(null)
  const [error, setError] = useState(null)

  useEffect(() => {
    getJson(`/api/handles/${handleId}/schedule`)
      .then((body) => { if (body) setSchedule(body) })
      .catch((failure) => setError(failure.message))
  }, [handleId])

  const save = (draft) => {
    setError(null)
    return send('PUT', `/api/handles/${handleId}/schedule`, draft)
      .then((body) => { if (body) setSchedule(body) })
      .catch((failure) => setError(failure.message))
  }

  const saveTrackingWindow = (days) => {
    setError(null)
    return send('PUT', `/api/handles/${handleId}/tracking-window`, { days })
      .then((body) => { if (body) setSchedule(body) })
      .catch((failure) => setError(failure.message))
  }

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
      {schedule?.pushedTimes?.length > 0 && (
        <p role="status" className="notice">
          {schedule.pushedTimes.map((push) => `${push.requested} was moved to ${push.assigned}: its slot had no room `
            + 'for this Handle\'s expected cost.').join(' ')}
        </p>
      )}
      {schedule?.gapLongerThanTrackingWindow && <p role="note" className="notice">{gapWarning(schedule)}</p>}
      {schedule && canChange && <ScheduleForm key={JSON.stringify(schedule)} schedule={schedule} onSave={save} />}
      {schedule && canChange && (
        <TrackingWindowForm key={schedule.trackingWindowDays} days={schedule.trackingWindowDays} onSave={saveTrackingWindow} />
      )}
    </>
  )
}

function ScheduleForm({ schedule, onSave }) {
  const [times, setTimes] = useState(schedule.times.join(', '))
  const [dayRule, setDayRule] = useState(schedule.dayRule)
  const [weekdays, setWeekdays] = useState(schedule.weekdays ?? [])
  const [monthDays, setMonthDays] = useState((schedule.monthDays ?? []).join(', '))
  const [everyDays, setEveryDays] = useState(schedule.everyDays ?? 2)
  const [startDate, setStartDate] = useState(schedule.startDate ?? '')
  const [saving, setSaving] = useState(false)

  const toggleWeekday = (day) => setWeekdays((current) => (current.includes(day)
    ? current.filter((picked) => picked !== day)
    : [...current, day]))

  const submit = (event) => {
    event.preventDefault()
    setSaving(true)
    const draft = { times: listOf(times), dayRule }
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
      <button type="submit" disabled={saving}>Save schedule</button>
    </form>
  )
}

function TrackingWindowForm({ days, onSave }) {
  const [draft, setDraft] = useState(days)
  const [saving, setSaving] = useState(false)

  const submit = (event) => {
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

function listOf(text) {
  return text.split(',').map((item) => item.trim()).filter((item) => item !== '')
}
