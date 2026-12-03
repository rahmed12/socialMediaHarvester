import { useEffect, useState } from 'react'
import { getJson } from './api.js'

const number = new Intl.NumberFormat('en-US')

// The Rate Limits screen (Operators and Admins): how many units each Platform's runs used today in each quota
// bucket, the daily cap, and the reserve held back for Manual Runs. Scheduled runs stop at the cap minus the reserve.
export default function RateLimitsPage() {
  const [rateLimits, setRateLimits] = useState([])
  const [error, setError] = useState(null)

  useEffect(() => {
    getJson('/api/rate-limits')
      .then((body) => { if (body) setRateLimits(body) })
      .catch((failure) => setError(failure.message))
  }, [])

  return (
    <section aria-labelledby="rate-limits-heading">
      <h1 id="rate-limits-heading">Rate Limits</h1>
      {error && <p role="alert" className="error">{error}</p>}
      <table>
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
              <td>{number.format(rateLimit.used)}</td>
              <td>{number.format(rateLimit.cap)}</td>
              <td>{number.format(rateLimit.reserve)}</td>
              <td>{new Date(rateLimit.resetsAt).toLocaleString()}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}
