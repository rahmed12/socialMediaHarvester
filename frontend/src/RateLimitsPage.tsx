import { getJson } from './api.ts'
import { useLoad, useState } from './ui/index.ts'

const number = new Intl.NumberFormat('en-US')
// The backend names an API by its key; one it adds later shows as that key until it is named here.
const apiNames: Record<string, string> = { 'data-api': 'Data API', 'analytics-api': 'Analytics API' }

interface RateLimit {
  platform: string
  platformName: string
  api: string
  used: number
  cap: number
  reserve: number
  resetsAt: string
}

interface PlatformFlag {
  platform: string
  platformName: string
  setting: string
  meaning: string
  on: boolean
}

// Scheduled runs stop at the daily cap minus the reserve held back for Manual Runs, so a bar turns amber once
// they reach the reserve. YouTube has two Rate Limits, one per API.
export default function RateLimitsPage() {
  const [rateLimits, setRateLimits] = useState<RateLimit[]>([])
  const [flags, setFlags] = useState<PlatformFlag[]>([])
  const { error } = useLoad(() => Promise.all([
    getJson<RateLimit[]>('/api/rate-limits').then((body) => { if (body) setRateLimits(body) }),
    getJson<PlatformFlag[]>('/api/rate-limits/flags').then((body) => { if (body) setFlags(body) }),
  ]), [])

  return (
    <section aria-labelledby="rate-limits-heading">
      <h1 id="rate-limits-heading">Rate Limits</h1>
      {error && <p role="alert" className="error">{error}</p>}
      <table aria-label="Rate Limits per API">
        <thead>
          <tr>
            <th>Platform</th>
            <th>API</th>
            <th>Used</th>
            <th>Cap</th>
            <th>Reserve</th>
            <th>Resets at</th>
          </tr>
        </thead>
        <tbody>
          {rateLimits.map((rateLimit) => (
            <tr key={`${rateLimit.platform} ${rateLimit.api}`}>
              <td>{rateLimit.platformName}</td>
              <td>{apiName(rateLimit)}</td>
              <td>
                {number.format(rateLimit.used)}
                <meter
                  className="gauge"
                  aria-label={usage(rateLimit)}
                  min={0}
                  max={rateLimit.cap}
                  high={rateLimit.cap - rateLimit.reserve}
                  value={rateLimit.used}
                />
              </td>
              <td>{number.format(rateLimit.cap)}</td>
              <td>{number.format(rateLimit.reserve)}</td>
              <td>{new Date(rateLimit.resetsAt).toLocaleString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <h2 id="platform-switches-heading">Platform switches</h2>
      <table aria-labelledby="platform-switches-heading">
        <thead>
          <tr>
            <th>Platform</th>
            <th>Setting</th>
            <th>State</th>
            <th>When on</th>
          </tr>
        </thead>
        <tbody>
          {flags.map((flag) => (
            <tr key={`${flag.platform} ${flag.setting}`}>
              <td>{flag.platformName}</td>
              <td><code>{flag.setting}</code></td>
              <td>{flag.on ? 'On' : 'Off'}</td>
              <td>{flag.meaning}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

function usage(rateLimit: RateLimit) {
  return `${rateLimit.platformName} ${apiName(rateLimit)}: ${number.format(rateLimit.used)} of ${number.format(rateLimit.cap)} used`
}

function apiName(rateLimit: RateLimit) {
  return apiNames[rateLimit.api] ?? rateLimit.api
}
