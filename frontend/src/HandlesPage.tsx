import { getJson } from './api.ts'
import HandlesTable, { type HandleRow } from './HandlesTable.tsx'
import { WholePlatformManualRun } from './ManualRunForm.tsx'
import { useCallback, useEffect, useState } from './ui/index.ts'

interface HandlesPageProps {
  canChange?: boolean
  canRestart?: boolean
}

// The Handles screen: every Handle with its Brand and Platform. Every role sees it; Operators and Admins
// (canRestart) restart Stopped Handles and start Manual Runs on one Handle or a whole Platform; Admins also change
// Handles.
export default function HandlesPage({ canChange, canRestart }: HandlesPageProps) {
  const [handles, setHandles] = useState<HandleRow[]>([])
  const [error, setError] = useState<string | null>(null)

  const load = useCallback(() => getJson('/api/handles').then((body) => { if (body) setHandles(body) }), [])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  const change = (action: () => Promise<unknown>) => {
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
