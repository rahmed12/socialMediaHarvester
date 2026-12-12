import { getJson } from './api.ts'
import { useEffect, useState } from './ui/index.ts'

const number = new Intl.NumberFormat('en-US')

interface RateLimit {
  platform: string
  platformName: string
  bucket: string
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

// The Rate Limits screen (Operators and Admins): how many units each Platform's runs used today in each quota
// bucket, the daily cap, and the reserve held back for Manual Runs. Scheduled runs stop at the cap minus the reserve.
// Each bucket's use is drawn as a bar, amber once scheduled runs reach the reserve.
// Below them, the Platform switches that decide what may be collected, such as Facebook's public-pages flag.
export default function RateLimitsPage() {
  const [rateLimits, setRateLimits] = useState<RateLimit[]>([])
  const [flags, setFlags] = useState<PlatformFlag[]>([])
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    getJson('/api/rate-limits')
      .then((body: RateLimit[] | null) => { if (body) setRateLimits(body) })
      .catch((failure: Error) => setError(failure.message))
    getJson('/api/rate-limits/flags')
      .then((body: PlatformFlag[] | null) => { if (body) setFlags(body) })
      .catch((failure: Error) => setError(failure.message))
  }, [])

  return (
    <section aria-labelledby="rate-limits-heading">
      <h1 id="rate-limits-heading">Rate Limits</h1>
      {error && <p role="alert" className="error">{error}</p>}
      <table aria-label="Quota buckets">
        <thead>
          <tr>
            <th>Platform</th>
            <th>Quota bucket</th>
            <th>Used</th>
            <th>Cap</th>
            <th>Reserve</th>
            <th>Resets at</th>
          </tr>
        </thead>
        <tbody>
          {rateLimits.map((rateLimit) => (
            <tr key={`${rateLimit.platform} ${rateLimit.bucket}`}>
              <td>{rateLimit.platformName}</td>
              <td>{rateLimit.bucket}</td>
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
  return `${rateLimit.platformName} ${rateLimit.bucket}: ${number.format(rateLimit.used)} of ${number.format(rateLimit.cap)} used`
}
