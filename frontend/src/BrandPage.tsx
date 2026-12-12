import { getJson, send } from './api.ts'
import { BrandCharts } from './Charts.tsx'
import ConnectLinksTab from './ConnectLinksTab.tsx'
import HandlesTable, { type HandleRow } from './HandlesTable.tsx'
import ManualRunForm from './ManualRunForm.tsx'
import { useCallback, useEffect, useState } from './ui/index.ts'

interface Brand {
  id: number
  name: string
}

interface Platform {
  key: string
  name: string
  enabled: boolean
}

interface NewHandle {
  platform: string
  name: string
}

interface BrandPageProps {
  brandId: string
  canChange?: boolean
  canRestart?: boolean
}

// One Brand, with its Handles and Charts tabs. Admins rename or remove the Brand and add, fix or remove its
// Handles, and have a Connect Links tab for sending account owners a Connect Link. Operators and Admins
// (canRestart) restart its Stopped Handles and start a Manual Run on the Brand, on one Platform or all of them.
export default function BrandPage({ brandId, canChange, canRestart }: BrandPageProps) {
  const [brand, setBrand] = useState<Brand | null>(null)
  const [handles, setHandles] = useState<HandleRow[]>([])
  const [removed, setRemoved] = useState(false)
  const [tab, setTab] = useState('handles')
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => Promise.all([
    getJson(`/api/brands/${brandId}`).then((body) => { if (body) setBrand(body) }),
    getJson(`/api/brands/${brandId}/handles`).then((body) => { if (body) setHandles(body) }),
  ]), [brandId])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  // Runs one change, then reloads; a refusal shows as the page's error and is passed on to the form.
  const change = (action: () => Promise<unknown>) => {
    setError(null)
    return action().then(load).catch((failure) => {
      setError(failure.message)
      throw failure
    })
  }
  const changeQuietly = (action: () => Promise<unknown>) => change(action).catch(() => {})

  const remove = () => {
    setError(null)
    send('DELETE', `/api/brands/${brandId}`)
      .then(() => setRemoved(true))
      .catch((failure) => setError(failure.message))
  }

  if (removed) {
    return <p>The Brand was removed. <a href="/brands">Back to Brands</a></p>
  }
  return (
    <section aria-labelledby="brand-heading">
      <h1 id="brand-heading">{brand ? brand.name : 'Brand'}</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {canChange && brand && (
        <>
          <RenameBrandForm brand={brand} onRename={(name) => change(() => send('PUT', `/api/brands/${brandId}/name`, { name }))} />
          <button type="button" onClick={remove}>Remove Brand and its Handles</button>
        </>
      )}
      {canRestart && brand && (
        <ManualRunForm
          label="Start Manual Run for this Brand"
          scope={{ brandId: Number(brandId) }}
          platforms={platformsOf(handles)}
          allPlatforms
        />
      )}
      <div role="tablist" aria-label="Brand tabs" className="tabs">
        <button type="button" role="tab" aria-selected={tab === 'handles'} onClick={() => setTab('handles')}>
          Handles
        </button>
        <button type="button" role="tab" aria-selected={tab === 'charts'} onClick={() => setTab('charts')}>
          Charts
        </button>
        {canChange && (
          <button type="button" role="tab" aria-selected={tab === 'links'} onClick={() => setTab('links')}>
            Connect Links
          </button>
        )}
      </div>
      {tab === 'handles' && (
        <div role="tabpanel" aria-label="Handles">
          {canChange && (
            <AddHandleForm onAdd={(handle) => change(() => send('POST', `/api/brands/${brandId}/handles`, handle))} />
          )}
          <HandlesTable handles={handles} canChange={canChange} canRestart={canRestart} change={changeQuietly} />
        </div>
      )}
      {tab === 'charts' && (
        <div role="tabpanel" aria-label="Charts">
          <BrandCharts brandId={brandId} />
        </div>
      )}
      {canChange && tab === 'links' && <ConnectLinksTab brandId={brandId} />}
    </section>
  )
}

// The Platforms the Brand has Handles on, each once.
function platformsOf(handles: HandleRow[]) {
  const byKey = new Map(handles.map((handle) => [handle.platform, { key: handle.platform, name: handle.platformName }]))
  return [...byKey.values()]
}

function RenameBrandForm({ brand, onRename }: { brand: Brand; onRename: (name: string) => Promise<unknown> }) {
  const [name, setName] = useState(brand.name)

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    onRename(name).catch(() => {})
  }

  return (
    <form aria-label="Rename Brand" onSubmit={submit}>
      <label>Brand name <input value={name} onChange={(e) => setName(e.target.value)} required /></label>
      <button type="submit">Rename</button>
    </form>
  )
}

function AddHandleForm({ onAdd }: { onAdd: (handle: NewHandle) => Promise<unknown> }) {
  const [platforms, setPlatforms] = useState<Platform[]>([])
  const [platform, setPlatform] = useState('')
  const [name, setName] = useState('')

  useEffect(() => {
    getJson('/api/platforms').then((body: Platform[] | null) => {
      const switchedOn = (body ?? []).filter((candidate) => candidate.enabled)
      setPlatforms(switchedOn)
      if (switchedOn.length > 0) setPlatform(switchedOn[0].key)
    }).catch(() => setPlatforms([]))
  }, [])

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    onAdd({ platform, name }).then(() => setName(''), () => {})
  }

  return (
    <form aria-label="Add Handle" onSubmit={submit}>
      <label>
        Platform
        <select value={platform} onChange={(e) => setPlatform(e.target.value)}>
          {platforms.map((candidate) => <option key={candidate.key} value={candidate.key}>{candidate.name}</option>)}
        </select>
      </label>
      <label>Handle name <input value={name} placeholder="@NBA" onChange={(e) => setName(e.target.value)} required /></label>
      <button type="submit" className="primary">Add Handle</button>
    </form>
  )
}
