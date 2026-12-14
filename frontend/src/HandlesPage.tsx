import { getJson } from './api.ts'
import HandlesTable, { type HandleRow } from './HandlesTable.tsx'
import { WholePlatformManualRun } from './ManualRunForm.tsx'
import { useLoad, useState } from './ui/index.ts'

interface HandlesPageProps {
  canChange?: boolean
  canRestart?: boolean
}

// Every role sees the Handles screen; the flags only decide which actions it offers, as the server decides and
// checks them (ADR 0016).
export default function HandlesPage({ canChange, canRestart }: HandlesPageProps) {
  const [handles, setHandles] = useState<HandleRow[]>([])

  const { error, change } = useLoad(() => getJson<HandleRow[]>('/api/handles').then((body) => { if (body) setHandles(body) }), [])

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
