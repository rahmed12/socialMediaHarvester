import { useCallback, useEffect, useState } from 'react'
import { getJson, send } from './api.js'
import { ROLES } from './roles.js'

const ROLE_LABELS = { VIEWER: 'Viewer', OPERATOR: 'Operator', ADMIN: 'Admin' }

// The Users screen: Admins add users, change roles, reset passwords and disable users.
export default function UsersPage() {
  const [users, setUsers] = useState([])
  const [error, setError] = useState(null)

  const load = useCallback(() => {
    return getJson('/api/users').then((body) => { if (body) setUsers(body) })
  }, [])

  useEffect(() => {
    load().catch((failure) => setError(failure.message))
  }, [load])

  // Runs one change, then reloads the list; a refusal shows as the page's error.
  const change = (action) => {
    setError(null)
    return action().then(load).catch((failure) => setError(failure.message))
  }

  return (
    <section aria-labelledby="users-heading">
      <h1 id="users-heading">Users</h1>
      <p><a href="/actuator">Actuator</a></p>
      {error && <p role="alert" className="error">{error}</p>}
      <AddUserForm onAdd={(user) => change(() => send('POST', '/api/users', user))} />
      <table>
        <thead>
          <tr><th>Email</th><th>Role</th><th>Status</th><th>Actions</th></tr>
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

function AddUserForm({ onAdd }) {
  const [email, setEmail] = useState('')
  const [temporaryPassword, setTemporaryPassword] = useState('')
  const [role, setRole] = useState('VIEWER')

  const submit = (event) => {
    event.preventDefault()
    onAdd({ email, temporaryPassword, role }).then(() => {
      setEmail('')
      setTemporaryPassword('')
    })
  }

  return (
    <form aria-label="Add user" onSubmit={submit}>
      <label>Email <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required /></label>
      <label>
        Temporary password
        <input type="password" value={temporaryPassword} minLength={12} required
          onChange={(e) => setTemporaryPassword(e.target.value)} />
      </label>
      <RoleSelect label="Role" value={role} onChange={setRole} />
      <button type="submit">Add user</button>
    </form>
  )
}

function UserRow({ user, change }) {
  const [newPassword, setNewPassword] = useState('')

  const resetPassword = (event) => {
    event.preventDefault()
    change(() => send('PUT', `/api/users/${user.id}/password`, { temporaryPassword: newPassword }))
      .then(() => setNewPassword(''))
  }

  return (
    <tr>
      <td>{user.email}</td>
      <td>
        <RoleSelect label={`Role of ${user.email}`} value={user.role} disabled={user.disabled}
          onChange={(role) => change(() => send('PUT', `/api/users/${user.id}/role`, { role }))} />
      </td>
      <td>{user.disabled ? 'Disabled' : 'Active'}</td>
      <td>
        {!user.disabled && (
          <>
            <form aria-label={`Reset password of ${user.email}`} onSubmit={resetPassword}>
              <label>
                New temporary password
                <input type="password" value={newPassword} minLength={12} required
                  onChange={(e) => setNewPassword(e.target.value)} />
              </label>
              <button type="submit">Reset password</button>
            </form>
            <button type="button" onClick={() => change(() => send('POST', `/api/users/${user.id}/disable`))}>
              Disable {user.email}
            </button>
          </>
        )}
      </td>
    </tr>
  )
}

function RoleSelect({ label, value, onChange, disabled }) {
  return (
    <select aria-label={label} value={value} disabled={disabled} onChange={(e) => onChange(e.target.value)}>
      {ROLES.map((role) => <option key={role} value={role}>{ROLE_LABELS[role]}</option>)}
    </select>
  )
}
