import { useCallback, useEffect, useState } from 'react'
import { getJson } from './api.js'
import HandlesTable from './HandlesTable.jsx'
import { WholePlatformManualRun } from './ManualRunForm.jsx'

// The Handles screen: every Handle with its Brand and Platform. Every role sees it; Operators and Admins
// (canRestart) restart Stopped Handles and start Manual Runs on one Handle or a whole Platform; Admins also change
// Handles.
export default function HandlesPage({ canChange, canRestart }) {
  const [handles, setHandles] = useState([])
  const [error, setError] = useState(null)

  const load = useCallback(() => getJson('/api/handles').then((body) => { if (body) setHandles(body) }), [])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  const change = (action) => {
    setError(null)
    return action().then(load).catch((failure) => setError(failure.message))
  }

  return (
    <section aria-labelledby="handles-heading">
      <h1 id="handles-heading">Handles</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {canRestart && <WholePlatformManualRun />}
      <HandlesTable
        handles={handles}
        showBrand
        canChange={canChange}
        canRestart={canRestart}
        canStartRuns={canRestart}
        change={change}
      />
    </section>
  )
}
