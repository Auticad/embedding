import { useState, type FormEvent } from 'react'
import { useAuth } from '../auth'

export default function LoginPage() {
  const { signIn } = useAuth()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError(null)
    try {
      await signIn(username.trim(), password)
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="page page-center">
      <div className="container container-tight py-4">
        <div className="text-center mb-4">
          <h1 className="fw-bold">EMBEDDING</h1>
          <div className="text-secondary">Chiedi ai tuoi documenti</div>
        </div>
        <form className="card card-md" onSubmit={submit}>
          <div className="card-body">
            <h2 className="card-title text-center mb-4">Accedi</h2>
            {error && <div className="alert alert-danger">{error}</div>}
            <div className="mb-3">
              <label className="form-label" htmlFor="u">Utente</label>
              <input id="u" className="form-control" autoComplete="username" value={username} onChange={(e) => setUsername(e.target.value)} autoFocus required />
            </div>
            <div className="mb-3">
              <label className="form-label" htmlFor="p">Password</label>
              <input id="p" type="password" className="form-control" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
            </div>
            <button className="btn btn-primary w-100" disabled={busy}>
              {busy ? 'Accesso...' : 'Accedi'}
            </button>
          </div>
        </form>
      </div>
    </div>
  )
}
