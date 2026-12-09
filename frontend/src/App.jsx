import { useCallback, useEffect, useRef, useState } from 'react'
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
import ClientApp from './ClientApp'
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
  const [theme, setTheme] = useState(() => {
    const savedTheme = window.localStorage.getItem('hair-theme')
    if (savedTheme === 'light' || savedTheme === 'dark') return savedTheme
    return window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'
  })
  const [user, setUser] = useState(null)
  const [profile, setProfile] = useState(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})
  const [toast, setToast] = useState({ message: '', type: '' })
  const [nombre, setNombre] = useState('')
  const [apellidos, setApellidos] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [passwordVisible, setPasswordVisible] = useState(false)
  const registering = useRef(false)
  const profileRequests = useRef(new Map())
  const toastTimer = useRef(null)

  const syncProfile = useCallback(async (firebaseUser) => {
    const requests = profileRequests.current
    let request = requests.get(firebaseUser.uid)
    if (!request) {
      request = apiRequest('/api/auth/me', {}, firebaseUser)
      requests.set(firebaseUser.uid, request)
    }

    try {
      return await request
    } finally {
      if (requests.get(firebaseUser.uid) === request) {
        requests.delete(firebaseUser.uid)
      }
    }
  }, [])

  useEffect(() => {
    document.documentElement.dataset.theme = theme
    window.localStorage.setItem('hair-theme', theme)
  }, [theme])

  useEffect(() => () => window.clearTimeout(toastTimer.current), [])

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
        const currentProfile = await syncProfile(currentUser)
        setProfile(currentProfile)
        setError('')
      } catch (requestError) {
        setError(requestError.message)
      } finally {
        setLoading(false)
      }
    })
  }, [syncProfile])

  function showToast(message, type = '') {
    window.clearTimeout(toastTimer.current)
    setToast({ message, type })
    toastTimer.current = window.setTimeout(() => {
      setToast({ message: '', type: '' })
    }, 2800)
  }

  function clearFieldError(field) {
    setFieldErrors((currentErrors) => {
      if (!currentErrors[field]) return currentErrors
      const nextErrors = { ...currentErrors }
      delete nextErrors[field]
      return nextErrors
    })
  }

  function validateForm() {
    const nextErrors = {}
    const normalizedEmail = email.trim()

    if (!normalizedEmail) {
      nextErrors.email = 'Introduce tu correo electrónico.'
    } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(normalizedEmail)) {
      nextErrors.email = 'Introduce un correo electrónico válido.'
    }

    if (!password) {
      nextErrors.password = 'Introduce tu contraseña.'
    } else if (mode === 'register' && password.length < 6) {
      nextErrors.password = 'La contraseña debe tener al menos 6 caracteres.'
    }

    if (mode === 'register' && !nombre.trim()) {
      nextErrors.nombre = 'Introduce tu nombre.'
    }
    if (mode === 'register' && !apellidos.trim()) {
      nextErrors.apellidos = 'Introduce tus apellidos.'
    }

    setFieldErrors(nextErrors)
    return Object.keys(nextErrors).length === 0
  }

  async function submit(event) {
    event.preventDefault()
    setError('')
    if (!validateForm()) return

    setBusy(true)
    try {
      if (!auth) {
        throw new Error('Completa la configuración de Firebase en frontend/.env.')
      }
      if (mode === 'register') {
        registering.current = true
        const credential = await createUserWithEmailAndPassword(auth, email.trim(), password)
        let profileUpdateError = ''
        try {
          await updateProfile(credential.user, {
            displayName: `${nombre.trim()} ${apellidos.trim()}`.trim(),
          })
        } catch (profileError) {
          profileUpdateError = firebaseErrorMessage(profileError)
        }
        await credential.user.getIdToken(true)
        setUser(credential.user)
        setProfile(await syncProfile(credential.user))
        if (profileUpdateError) {
          const warning = `La cuenta se creó y sincronizó, pero no se pudo actualizar el nombre: ${profileUpdateError}`
          setError(warning)
          showToast('Cuenta sincronizada con el nombre predeterminado.', 'bad')
        } else {
          showToast('Cuenta creada correctamente.')
        }
      } else {
        const credential = await signInWithEmailAndPassword(auth, email.trim(), password)
        setUser(credential.user)
        setProfile(await syncProfile(credential.user))
        showToast('Sesión iniciada correctamente.')
      }
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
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
      const credential = await signInWithPopup(auth, new GoogleAuthProvider())
      setUser(credential.user)
      setProfile(await syncProfile(credential.user))
      showToast('Sesión iniciada correctamente.')
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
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
      showToast('Sesión cerrada.')
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
    }
  }

  if (user && profile) {
    if (profile.rol === 'ADMIN') {
      return (
        <div id="app">
          <main>
            <section aria-labelledby="admin-title" className="card admin-panel">
              <h1 id="admin-title">Panel de Administrador</h1>
              <p>Interfaz en mantenimiento</p>
              {error && <p className="err" role="alert">{error}</p>}
              <button className="btn" disabled={busy} onClick={logout} type="button">
                Cerrar sesión
              </button>
            </section>
          </main>
        </div>
      )
    }

    return (
      <ClientApp
        authError={error}
        onLogout={logout}
        onThemeChange={() => setTheme((currentTheme) => currentTheme === 'dark' ? 'light' : 'dark')}
        profile={profile}
      />
    )
  }

  const subtitle = user
    ? 'Gestiona tu cuenta y tus citas'
    : mode === 'register'
      ? 'Crea tu cuenta para reservar tu cita'
      : 'Inicia sesión para reservar tu cita'

  return (
    <div id="app">
      <header className="top">
        <button
          aria-label={`Cambiar a tema ${theme === 'dark' ? 'claro' : 'oscuro'}`}
          className="ib"
          onClick={() => setTheme((currentTheme) => currentTheme === 'dark' ? 'light' : 'dark')}
          title="Cambiar tema"
          type="button"
        >
          ◐
        </button>
      </header>

      <main>
        <div className="brand">
          <div aria-hidden="true" className="logo">✂</div>
          <h1>hAIr</h1>
          <p>{subtitle}</p>
        </div>

        {!firebaseConfigured ? (
          <div className="card notice" role="status">
            Firebase todavía no está configurado. Copia <code>frontend/.env.example</code> a
            <code> frontend/.env.local</code> y rellena la configuración de tu aplicación web.
          </div>
        ) : loading ? (
          <div className="card status-card" role="status">
            <span aria-hidden="true" className="spin" />
            <span>Comprobando sesión...</span>
          </div>
        ) : user && profile ? (
          <section aria-labelledby="account-title" className="card account-panel">
            <div>
              <p className="eyebrow">TU CUENTA</p>
              <h2 id="account-title">{profile.nombre} {profile.apellidos}</h2>
              <p className="account-email">{profile.email}</p>
            </div>
            <div className="account-meta">
              <span>Rol</span>
              <strong>{profile.rol}</strong>
            </div>
            {error && <p className="err" role="alert">{error}</p>}
            <button className="btn" disabled={busy} onClick={logout} type="button">
              Cerrar sesión
            </button>
          </section>
        ) : user ? (
          <section aria-labelledby="account-title" className="card account-panel">
            <div>
              <p className="eyebrow">TU CUENTA</p>
              <h2 id="account-title">Sesión iniciada</h2>
              <p className="account-email">Sincronizando tu perfil con el backend...</p>
            </div>
            {error && <p className="err" role="alert">{error}</p>}
            <button className="btn" disabled={busy} onClick={logout} type="button">
              Cerrar sesión
            </button>
          </section>
        ) : (
          <>
            <form className="card" noValidate onSubmit={submit}>
              {mode === 'register' && (
                <div className="name-fields">
                  <div>
                    <label className="lb" htmlFor="nombre">Nombre</label>
                    <input
                      autoComplete="given-name"
                      aria-describedby={fieldErrors.nombre ? 'e-nombre' : undefined}
                      aria-invalid={Boolean(fieldErrors.nombre)}
                      className="in"
                      id="nombre"
                      onChange={(event) => {
                        setNombre(event.target.value)
                        clearFieldError('nombre')
                      }}
                      placeholder="Tu nombre"
                      value={nombre}
                    />
                    {fieldErrors.nombre && <p className="msg" id="e-nombre">{fieldErrors.nombre}</p>}
                  </div>
                  <div>
                    <label className="lb" htmlFor="apellidos">Apellidos</label>
                    <input
                      autoComplete="family-name"
                      aria-describedby={fieldErrors.apellidos ? 'e-apellidos' : undefined}
                      aria-invalid={Boolean(fieldErrors.apellidos)}
                      className="in"
                      id="apellidos"
                      onChange={(event) => {
                        setApellidos(event.target.value)
                        clearFieldError('apellidos')
                      }}
                      placeholder="Tus apellidos"
                      value={apellidos}
                    />
                    {fieldErrors.apellidos && (
                      <p className="msg" id="e-apellidos">{fieldErrors.apellidos}</p>
                    )}
                  </div>
                </div>
              )}

              <div>
                <label className="lb" htmlFor="email">Correo electrónico</label>
                <input
                  autoComplete="email"
                  aria-describedby={fieldErrors.email ? 'e-email' : undefined}
                  aria-invalid={Boolean(fieldErrors.email)}
                  className="in"
                  id="email"
                  inputMode="email"
                  onChange={(event) => {
                    setEmail(event.target.value)
                    clearFieldError('email')
                  }}
                  placeholder="tucorreo@ejemplo.com"
                  type="email"
                  value={email}
                />
                {fieldErrors.email && <p className="msg" id="e-email">{fieldErrors.email}</p>}
              </div>

              <div>
                <label className="lb" htmlFor="pass">Contraseña</label>
                <div className="pw">
                  <input
                    autoComplete={mode === 'register' ? 'new-password' : 'current-password'}
                    aria-describedby={fieldErrors.password ? 'e-pass' : undefined}
                    aria-invalid={Boolean(fieldErrors.password)}
                    className="in"
                    id="pass"
                    onChange={(event) => {
                      setPassword(event.target.value)
                      clearFieldError('password')
                    }}
                    placeholder="Tu contraseña"
                    type={passwordVisible ? 'text' : 'password'}
                    value={password}
                  />
                  <button
                    aria-label={passwordVisible ? 'Ocultar contraseña' : 'Mostrar contraseña'}
                    aria-pressed={passwordVisible}
                    className="eye"
                    onClick={() => setPasswordVisible((visible) => !visible)}
                    type="button"
                  >
                    {passwordVisible ? 'Ocultar' : 'Ver'}
                  </button>
                </div>
                {fieldErrors.password && <p className="msg" id="e-pass">{fieldErrors.password}</p>}
              </div>

              {error && <p className="err" role="alert">{error}</p>}

              <button className="btn p" disabled={busy} type="submit">
                {busy && <span aria-hidden="true" className="spin" />}
                {busy ? 'Un momento...' : mode === 'register' ? 'Crear cuenta' : 'Iniciar sesión'}
              </button>

              <div aria-hidden="true" className="sep">o</div>

              <button className="btn" disabled={busy} onClick={loginWithGoogle} type="button">
                <svg aria-hidden="true" viewBox="0 0 48 48">
                  <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
                  <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
                  <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
                  <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
                </svg>
                <span>Continuar con Google</span>
              </button>
            </form>

            <p className="foot">
              {mode === 'register' ? '¿Ya tienes cuenta?' : '¿No tienes cuenta?'}{' '}
              <button
                className="text-link"
                onClick={() => {
                  setMode((currentMode) => currentMode === 'login' ? 'register' : 'login')
                  setFieldErrors({})
                  setError('')
                }}
                type="button"
              >
                {mode === 'register' ? 'Iniciar sesión' : 'Crear cuenta'}
              </button>
            </p>
          </>
        )}
      </main>

      <div
        aria-atomic="true"
        className={`toast${toast.type ? ` ${toast.type}` : ''}${toast.message ? ' on' : ''}`}
        id="toast"
        role="status"
      >
        {toast.message}
      </div>
    </div>
  )
}

export default App
