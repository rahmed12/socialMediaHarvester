import { getJson, send } from './api.ts'
import { useCallback, useEffect, useState } from './ui/index.ts'

interface PlatformCounts {
  platform: string
  platformName: string
  handles: number
  authorized: number
  stopped: number
  needsReconnect: number
  revoked: number
}

interface BrandSummary {
  id: number
  name: string
  platforms: PlatformCounts[]
}

// The Brands list: each Brand's Handles per Platform, how many are Authorized, and problem chips.
// Every role sees it; Admins also add Brands.
export default function BrandsPage({ canChange }: { canChange: boolean }) {
  const [brands, setBrands] = useState<BrandSummary[]>([])
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => getJson('/api/brands').then((body) => { if (body) setBrands(body) }), [])

  useEffect(() => {
    load().catch((failure: Error) => setError(failure.message))
  }, [load])

  const add = (name: string): Promise<void> => {
    setError(null)
    return send('POST', '/api/brands', { name }).then(load).catch((failure: Error) => {
      setError(failure.message)
      throw failure
    })
  }

  return (
    <section aria-labelledby="brands-heading">
      <h1 id="brands-heading">Brands</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {canChange && <AddBrandForm onAdd={add} />}
      <table>
        <thead>
          <tr><th>Brand</th><th>Handles</th></tr>
        </thead>
        <tbody>
          {brands.map((brand) => (
            <tr key={brand.id}>
              <td><a href={`/brands/${brand.id}`}>{brand.name}</a></td>
              <td>
                {brand.platforms.length === 0 && 'No Handles yet'}
                <ul className="platform-counts">
                  {brand.platforms.map((platform) => <PlatformCount key={platform.platform} platform={platform} />)}
                </ul>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  )
}

function PlatformCount({ platform }: { platform: PlatformCounts }) {
  return (
    <li>
      {platform.platformName}: {platform.handles} {platform.handles === 1 ? 'Handle' : 'Handles'},{' '}
      {platform.authorized} Authorized
      {platform.stopped > 0 && <span className="chip bad">{platform.stopped} Stopped</span>}
      {platform.needsReconnect > 0 && (
        <span className="chip warn">
          {platform.needsReconnect} {platform.needsReconnect === 1 ? 'Needs' : 'Need'} reconnect
        </span>
      )}
      {platform.revoked > 0 && <span className="chip bad">{platform.revoked} Revoked</span>}
    </li>
  )
}

function AddBrandForm({ onAdd }: { onAdd: (name: string) => Promise<void> }) {
  const [name, setName] = useState('')

  const submit = (event: Event) => {
    event.preventDefault()
    onAdd(name).then(() => setName(''), () => {})
  }

  return (
    <form aria-label="Add Brand" onSubmit={submit}>
      <label>Name <input value={name} onChange={(e) => setName(e.target.value)} required /></label>
      <button type="submit" className="primary">Add Brand</button>
    </form>
  )
}
