import { useEffect, useRef, useState } from 'react'
import {
  createUserWithEmailAndPassword,
  GoogleAuthProvider,
  onAuthStateChanged,
  signInWithEmailAndPassword,
  signInWithPopup,
  signOut,
  updateProfile,
} from 'firebase/auth'
import { apiRequest } from './services/api'
import { auth, firebaseConfigured } from './services/firebase'
import './App.css'

function firebaseErrorMessage(error) {
  const messages = {
    'auth/email-already-in-use': 'Ya existe una cuenta con ese correo.',
    'auth/invalid-credential': 'El correo o la contraseña no son correctos.',
    'auth/invalid-email': 'Introduce un correo electrónico válido.',
    'auth/popup-closed-by-user': 'Se cerró la ventana de Google antes de terminar.',
    'auth/weak-password': 'La contraseña debe tener al menos 6 caracteres.',
  }
  return messages[error.code] || error.message || 'No se pudo completar la autenticación.'
}

function App() {
  const [mode, setMode] = useState('login')
  const [user, setUser] = useState(null)
  const [profile, setProfile] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [nombre, setNombre] = useState('')
  const [apellidos, setApellidos] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const registering = useRef(false)

  useEffect(() => {
    if (!auth) {
      return undefined
    }

    return onAuthStateChanged(auth, async (currentUser) => {
      setUser(currentUser)
      setProfile(null)
      if (!currentUser) {
        setLoading(false)
        return
      }
      if (registering.current) {
        setLoading(false)
        return
      }

      setLoading(true)
      try {
        const currentProfile = await apiRequest('/api/auth/me')
        setProfile(currentProfile)
        setError('')
      } catch (requestError) {
        setError(requestError.message)
      } finally {
        setLoading(false)
      }
    })
  }, [])

  async function submit(event) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      if (!auth) {
        throw new Error('Completa la configuración de Firebase en frontend/.env.')
      }
      if (mode === 'register') {
        registering.current = true
        const credential = await createUserWithEmailAndPassword(auth, email, password)
        await updateProfile(credential.user, {
          displayName: `${nombre.trim()} ${apellidos.trim()}`.trim(),
        })
        await credential.user.getIdToken(true)
        setUser(credential.user)
        setProfile(await apiRequest('/api/auth/me'))
      } else {
        await signInWithEmailAndPassword(auth, email, password)
      }
    } catch (authError) {
      setError(firebaseErrorMessage(authError))
    } finally {
      registering.current = false
      setBusy(false)
    }
  }

  async function loginWithGoogle() {
    if (!auth) return
    setBusy(true)
    setError('')
    try {
      await signInWithPopup(auth, new GoogleAuthProvider())
    } catch (authError) {
      setError(firebaseErrorMessage(authError))
    } finally {
      setBusy(false)
    }
  }

  async function logout() {
    if (!auth) return
    setError('')
    try {
      await signOut(auth)
      setProfile(null)
    } catch (authError) {
      setError(firebaseErrorMessage(authError))
    }
  }

  return (
    <main className="app-shell">
      <section className="auth-card" aria-labelledby="page-title">
        <div className="brand-mark" aria-hidden="true">h</div>
        <p className="eyebrow">GESTOR DE CITAS</p>
        <h1 id="page-title">Bienvenido a hAIr</h1>
        <p className="intro">Accede para gestionar tus citas de peluquería.</p>

        {!firebaseConfigured ? (
          <div className="notice" role="status">
            Firebase todavía no está configurado. Copia <code>frontend/.env.example</code> a
            <code> frontend/.env.local</code> y rellena la configuración de tu aplicación web.
          </div>
        ) : loading ? (
          <p className="status" role="status">Comprobando sesión...</p>
        ) : user && profile ? (
          <div className="account-panel">
            <p className="status">Sesión iniciada</p>
            <h2>{profile.nombre} {profile.apellidos}</h2>
            <p>{profile.email}</p>
            <p className="role">Rol: {profile.rol}</p>
            <button className="secondary-button" onClick={logout} type="button">Cerrar sesión</button>
          </div>
        ) : user ? (
          <div className="account-panel">
            <p className="status">Sesión iniciada en Firebase</p>
            {error
              ? <p className="error" role="alert">{error}</p>
              : <p>Sincronizando el perfil con el backend...</p>}
            <button className="secondary-button" onClick={logout} type="button">Cerrar sesión</button>
          </div>
        ) : (
          <>
            <div className="mode-switch" role="group" aria-label="Tipo de acceso">
              <button
                className={mode === 'login' ? 'selected' : ''}
                onClick={() => setMode('login')}
                type="button"
              >
                Iniciar sesión
              </button>
              <button
                className={mode === 'register' ? 'selected' : ''}
                onClick={() => setMode('register')}
                type="button"
              >
                Crear cuenta
              </button>
            </div>

            <form onSubmit={submit}>
              {mode === 'register' && (
                <div className="name-fields">
                  <label>
                    Nombre
                    <input
                      autoComplete="given-name"
                      onChange={(event) => setNombre(event.target.value)}
                      required
                      value={nombre}
                    />
                  </label>
                  <label>
                    Apellidos
                    <input
                      autoComplete="family-name"
                      onChange={(event) => setApellidos(event.target.value)}
                      required
                      value={apellidos}
                    />
                  </label>
                </div>
              )}
              <label>
                Correo electrónico
                <input
                  autoComplete="email"
                  onChange={(event) => setEmail(event.target.value)}
                  required
                  type="email"
                  value={email}
                />
              </label>
              <label>
                Contraseña
                <input
                  autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                  minLength="6"
                  onChange={(event) => setPassword(event.target.value)}
                  required
                  type="password"
                  value={password}
                />
              </label>
              <button className="primary-button" disabled={busy} type="submit">
                {busy ? 'Un momento...' : mode === 'register' ? 'Crear cuenta' : 'Iniciar sesión'}
              </button>
            </form>

            <div className="divider"><span>o continúa con</span></div>
            <button
              className="google-button"
              disabled={busy}
              onClick={loginWithGoogle}
              type="button"
            >
              <span className="google-mark" aria-hidden="true">G</span>
              Continuar con Google
            </button>
            {error && <p className="error secondary-error" role="alert">{error}</p>}
          </>
        )}
      </section>
    </main>
  )
}

export default App
