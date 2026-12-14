import { getJson } from './api.ts'
import { connectFailureOf, type ConnectFailure } from './connectFailure.ts'
import { ConnectProblem } from './ConnectProblem.tsx'
import { useLoad, useState } from './ui/index.ts'

// Where the server sends an account owner whose Platform Login went wrong: what went wrong, kept in their session.
export default function ConnectProblemPage() {
  const [failure, setFailure] = useState<ConnectFailure | null>(null)

  useLoad(() => getJson('/api/connect/problem')
    .catch((problem: Error) => setFailure(connectFailureOf(problem))), [])

  return (
    <main className="public">
      <ConnectProblem failure={failure} />
    </main>
  )
}
