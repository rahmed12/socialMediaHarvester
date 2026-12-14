import { getJson, send } from './api.ts'
import { ROLES, type Role } from './roles.ts'
import { useLoad, useState } from './ui/index.ts'

const ROLE_LABELS: Record<Role, string> = { VIEWER: 'Viewer', OPERATOR: 'Operator', ADMIN: 'Admin' }

// The API never sends a user's email; the page names users by username.
interface User {
  id: number
  username: string
  role: Role
  disabled: boolean
}

interface NewUser {
  email: string
  username: string
  temporaryPassword: string
  role: Role
}

// The username rules (GLOSSARY.md) as the browser checks them; the server checks them again.
const USERNAME_RULES = {
  maxLength: 30,
  pattern: '[A-Za-z0-9._\\-]+',
  required: true,
  title: 'Up to 30 letters, digits, ".", "-" or "_"',
}

// Runs one change to the users; resolves once the list is reloaded or the refusal is shown.
type Change = (action: () => Promise<unknown>) => Promise<void>

// The Users screen: Admins add users, rename them, change roles, reset passwords and disable users.
export default function UsersPage() {
  const [users, setUsers] = useState<User[]>([])

  const { error, change } = useLoad(() => {
    return getJson<User[]>('/api/users').then((body) => { if (body) setUsers(body) })
  }, [])

  return (
    <section aria-labelledby="users-heading">
      <h1 id="users-heading">Users</h1>
      <p><a href="/actuator">Actuator</a></p>
      {error && <p role="alert" className="error">{error}</p>}
      <AddUserForm onAdd={(user) => change(() => send('POST', '/api/users', user))} />
      <table>
        <thead>
          <tr><th>Username</th><th>Role</th><th>Status</th><th>Actions</th></tr>
        </thead>
        <tbody>
          {users.map((user) => (
            <UserRow key={user.id} user={user} change={change} />
          ))}
        </tbody>
      </table>
    </section>
  )
}

function AddUserForm({ onAdd }: { onAdd: (user: NewUser) => Promise<void> }) {
  const [email, setEmail] = useState('')
  const [username, setUsername] = useState('')
  const [temporaryPassword, setTemporaryPassword] = useState('')
  const [role, setRole] = useState<Role>('VIEWER')

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    onAdd({ email, username, temporaryPassword, role }).then(() => {
      setEmail('')
      setUsername('')
      setTemporaryPassword('')
    })
  }

  return (
    <form aria-label="Add user" onSubmit={submit}>
      <label>Email <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required /></label>
      <label>
        Username
        <input value={username} {...USERNAME_RULES} onChange={(e) => setUsername(e.target.value)} />
      </label>
      <label>
        Temporary password
        <input type="password" value={temporaryPassword} minLength={12} required
          onChange={(e) => setTemporaryPassword(e.target.value)} />
      </label>
      <RoleSelect label="Role" value={role} onChange={setRole} />
      <button type="submit" className="primary">Add user</button>
    </form>
  )
}

function UserRow({ user, change }: { user: User; change: Change }) {
  const [newPassword, setNewPassword] = useState('')

  const resetPassword = (event: SubmitEvent) => {
    event.preventDefault()
    change(() => send('PUT', `/api/users/${user.id}/password`, { temporaryPassword: newPassword }))
      .then(() => setNewPassword(''))
  }

  return (
    <tr>
      <td>{user.username}</td>
      <td>
        <RoleSelect label={`Role of ${user.username}`} value={user.role} disabled={user.disabled}
          onChange={(role) => change(() => send('PUT', `/api/users/${user.id}/role`, { role }))} />
      </td>
      <td>{user.disabled ? 'Disabled' : 'Active'}</td>
      <td>
        <RenameForm user={user} change={change} />
        {!user.disabled && (
          <>
            <form aria-label={`Reset password of ${user.username}`} onSubmit={resetPassword}>
              <label>
                New temporary password
                <input type="password" value={newPassword} minLength={12} required
                  onChange={(e) => setNewPassword(e.target.value)} />
              </label>
              <button type="submit">Reset password</button>
            </form>
            <button type="button" onClick={() => change(() => send('POST', `/api/users/${user.id}/disable`))}>
              Disable {user.username}
            </button>
          </>
        )}
      </td>
    </tr>
  )
}

// Changes only the username: the user still signs in with their email and password.
function RenameForm({ user, change }: { user: User; change: Change }) {
  const [newUsername, setNewUsername] = useState('')

  const rename = (event: SubmitEvent) => {
    event.preventDefault()
    change(() => send('PUT', `/api/users/${user.id}/username`, { username: newUsername }))
      .then(() => setNewUsername(''))
  }

  return (
    <form aria-label={`Rename ${user.username}`} onSubmit={rename}>
      <label>
        New username
        <input value={newUsername} {...USERNAME_RULES} onChange={(e) => setNewUsername(e.target.value)} />
      </label>
      <button type="submit">Rename</button>
    </form>
  )
}

interface RoleSelectProps {
  label: string
  value: Role
  onChange: (role: Role) => void
  disabled?: boolean
}

function RoleSelect({ label, value, onChange, disabled }: RoleSelectProps) {
  return (
    <select aria-label={label} value={value} disabled={disabled} onChange={(e) => onChange(e.target.value as Role)}>
      {ROLES.map((role) => <option key={role} value={role}>{ROLE_LABELS[role]}</option>)}
    </select>
  )
}
