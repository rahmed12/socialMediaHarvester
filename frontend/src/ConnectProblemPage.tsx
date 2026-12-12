import { getJson } from './api.ts'
import { ConnectProblem, connectFailureOf, type ConnectFailure } from './ConnectProblem.tsx'
import { useEffect, useState } from './ui/index.ts'

// Where the server sends an account owner whose Platform Login went wrong: what went wrong, kept in their session.
export default function ConnectProblemPage() {
  const [failure, setFailure] = useState<ConnectFailure | null>(null)

  useEffect(() => {
    getJson('/api/connect/problem')
      .catch((problem: Error) => setFailure(connectFailureOf(problem)))
  }, [])

  return (
    <main className="public">
      <ConnectProblem failure={failure} />
    </main>
  )
}
