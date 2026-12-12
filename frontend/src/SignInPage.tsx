import { signIn } from './api.ts'
import { useState } from './ui/index.ts'
import { navigate } from './ui/router.tsx'
import { returnPath } from './paths.ts'

type Problem = 'WRONG' | 'FAILED' | null

// The sign-in page at /login. Only the presence of ?logout is read from the URL, never its value: it shows the fixed
// "signed out" status after signing out. ?next= is the page to return to once signed in, followed only when it is a
// path in this app and never shown.
export default function SignInPage() {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [problem, setProblem] = useState<Problem>(null)
  const signedOut = new URLSearchParams(window.location.search).has('logout')

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    setProblem(null)
    signIn(email, password)
      .then((signedIn) => {
        if (signedIn) navigate(returnPath(window.location.search), { replace: true })
        else setProblem('WRONG')
      })
      .catch(() => setProblem('FAILED'))
  }

  return (
    <main className="sign-in">
      <form className="card" aria-labelledby="sign-in-heading" onSubmit={submit}>
        <h1 id="sign-in-heading">Sign in</h1>
        {problem === 'WRONG' && <p role="alert" className="error">Wrong email or password.</p>}
        {problem === 'FAILED' && <p role="alert" className="error">Could not sign in. Try again.</p>}
        {signedOut && !problem && <p role="status" className="notice">You have been signed out.</p>}
        <label>
          Email
          <input type="email" name="username" autoComplete="username" value={email} required autoFocus
            onChange={(e) => setEmail(e.target.value)} />
        </label>
        <label>
          Password
          <input type="password" name="password" autoComplete="current-password" value={password} required
            onChange={(e) => setPassword(e.target.value)} />
        </label>
        <button type="submit" className="primary">Sign in</button>
      </form>
    </main>
  )
}
