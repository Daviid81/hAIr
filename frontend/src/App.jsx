import { useCallback, useEffect, useRef, useState } from 'react'
import {
  createUserWithEmailAndPassword,
  GoogleAuthProvider,
  onAuthStateChanged,
  reload,
  signInWithEmailAndPassword,
  signInWithPopup,
  sendEmailVerification,
  signOut,
  updateProfile,
} from 'firebase/auth'
import { apiRequest } from './services/api'
import { auth, firebaseConfigured } from './services/firebase'
import BarberApp from './BarberApp'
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

function requiereVerificacionEmail(error, firebaseUser) {
  return error.status === 403
    && !firebaseUser.emailVerified
    && error.message === 'El correo de Firebase debe estar verificado para acceder.'
}

function nombreSugerido(displayName) {
  const partes = (displayName || '').trim().split(/\s+/).filter(Boolean)
  return {
    nombre: partes.shift() || '',
    apellidos: partes.join(' '),
  }
}

function perfilClienteValido(profile) {
  const nombre = profile?.nombre?.trim() || ''
  const apellidos = profile?.apellidos?.trim() || ''
  const telefono = profile?.telefono?.trim() || ''
  return nombre.length > 0
    && nombre.length <= 100
    && nombre.toLowerCase() !== 'usuario'
    && apellidos.length > 0
    && apellidos.length <= 150
    && apellidos.toLowerCase() !== 'sin especificar'
    && telefono.length <= 20
    && /^\+?[0-9][0-9 ()-]{6,19}$/.test(telefono)
}

function VerificarPerfil({
  profile,
  user,
  busy,
  error,
  theme,
  onSave,
  onLogout,
  onThemeChange,
}) {
  const sugerido = nombreSugerido(user.displayName)
  const [nombre, setNombre] = useState(() => (
    profile.nombre === 'Usuario' ? sugerido.nombre : profile.nombre
  ))
  const [apellidos, setApellidos] = useState(() => (
    profile.apellidos === 'Sin especificar' ? sugerido.apellidos : profile.apellidos
  ))
  const [telefono, setTelefono] = useState(profile.telefono || '')

  function submit(event) {
    event.preventDefault()
    void onSave({ nombre, apellidos, telefono })
  }

  return (
    <div id="app">
      <header className="top">
        <button
          aria-label={`Cambiar a tema ${theme === 'dark' ? 'claro' : 'oscuro'}`}
          className="ib"
          onClick={onThemeChange}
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
          <p>Completa tus datos antes de continuar</p>
        </div>
        <form className="card account-panel" onSubmit={submit}>
          <p>Indica un nombre, apellidos y teléfono válidos para completar tu perfil.</p>
          <div>
            <label className="lb" htmlFor="perfil-nombre">Nombre</label>
            <input
              autoComplete="given-name"
              className="in"
              id="perfil-nombre"
              maxLength={100}
              onChange={(event) => setNombre(event.target.value)}
              required
              value={nombre}
            />
          </div>
          <div>
            <label className="lb" htmlFor="perfil-apellidos">Apellidos</label>
            <input
              autoComplete="family-name"
              className="in"
              id="perfil-apellidos"
              maxLength={150}
              onChange={(event) => setApellidos(event.target.value)}
              required
              value={apellidos}
            />
          </div>
          <div>
            <label className="lb" htmlFor="perfil-telefono">Teléfono</label>
            <input
              autoComplete="tel"
              className="in"
              id="perfil-telefono"
              inputMode="tel"
              maxLength={20}
              onChange={(event) => setTelefono(event.target.value)}
              pattern="\+?[0-9][0-9 ()-]{6,19}"
              placeholder="+34 600 000 000"
              required
              title="Introduce un teléfono válido con prefijo opcional."
              type="tel"
              value={telefono}
            />
          </div>
          {error && <p className="err" role="alert">{error}</p>}
          <button className="btn p" disabled={busy} type="submit">
            {busy ? 'Guardando...' : 'Confirmar y continuar'}
          </button>
          <button className="btn" disabled={busy} onClick={onLogout} type="button">
            Cerrar sesión
          </button>
        </form>
      </main>
    </div>
  )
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
  const [profileVerified, setProfileVerified] = useState(false)
  const [verificationPending, setVerificationPending] = useState(false)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [fieldErrors, setFieldErrors] = useState({})
  const [toast, setToast] = useState({ message: '', type: '' })
  const [nombre, setNombre] = useState('')
  const [apellidos, setApellidos] = useState('')
  const [telefono, setTelefono] = useState('')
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

  const syncAccount = useCallback(async (firebaseUser) => {
    setUser(firebaseUser)
    setProfile(null)
    setProfileVerified(false)
    setVerificationPending(false)
    try {
      const currentProfile = await syncProfile(firebaseUser)
      setProfile(currentProfile)
      setProfileVerified(perfilClienteValido(currentProfile))
      setError('')
      return currentProfile
    } catch (requestError) {
      if (requiereVerificacionEmail(requestError, firebaseUser)) {
        setVerificationPending(true)
        setError('')
        return null
      }
      throw requestError
    }
  }, [syncProfile])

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
      setProfileVerified(false)
      setVerificationPending(false)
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
        await syncAccount(currentUser)
      } catch (requestError) {
        setError(requestError.message)
      } finally {
        setLoading(false)
      }
    })
  }, [syncAccount])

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
    if (mode === 'register' && !/^\+?[0-9][0-9 ()-]{6,19}$/.test(telefono.trim())) {
      nextErrors.telefono = 'Introduce un teléfono válido.'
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
        let verificationError = ''
        if (!credential.user.emailVerified) {
          try {
            await sendEmailVerification(credential.user)
          } catch (emailError) {
            verificationError = firebaseErrorMessage(emailError)
          }
        }
        await credential.user.getIdToken(true)
        const currentProfile = await syncAccount(credential.user)
        const updatedProfile = await apiRequest('/api/auth/me', {
          method: 'PATCH',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            nombre: nombre.trim(),
            apellidos: apellidos.trim(),
            telefono: telefono.trim(),
          }),
        }, credential.user)
        if (currentProfile) {
          setProfile(updatedProfile)
          setProfileVerified(true)
        }
        if (!currentProfile && !credential.user.emailVerified) {
          const warning = [
            'La cuenta está creada, pero debes verificar tu correo antes de acceder.',
            profileUpdateError && `No se pudo actualizar el nombre: ${profileUpdateError}`,
            verificationError && `No se pudo enviar el correo de verificación: ${verificationError}`,
          ].filter(Boolean).join(' ')
          setError(warning)
          showToast(verificationError
            ? 'No se pudo enviar la verificación.'
            : 'Revisa tu correo para verificar la cuenta.', verificationError ? 'bad' : '')
          return
        }
        if (profileUpdateError) {
          const warning = `La cuenta se creó y sincronizó, pero no se pudo actualizar el nombre: ${profileUpdateError}`
          setError(warning)
          showToast('Cuenta sincronizada con el nombre predeterminado.', 'bad')
        } else {
          showToast('Cuenta creada correctamente.')
        }
      } else {
        const credential = await signInWithEmailAndPassword(auth, email.trim(), password)
        const currentProfile = await syncAccount(credential.user)
        showToast(currentProfile
          ? 'Sesión iniciada correctamente.'
          : 'Verifica tu correo para acceder.')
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
      const currentProfile = await syncAccount(credential.user)
      showToast(currentProfile
        ? 'Sesión iniciada correctamente.'
        : 'Verifica tu correo para acceder.')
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
      setProfileVerified(false)
      setVerificationPending(false)
      showToast('Sesión cerrada.')
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
    }
  }

  async function guardarPerfilCliente(datosPerfil) {
    if (!user) return
    setBusy(true)
    setError('')
    try {
      const updatedProfile = await apiRequest('/api/auth/me', {
        method: 'PATCH',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(datosPerfil),
      }, user)
      setProfile(updatedProfile)
      setProfileVerified(true)
      showToast('Datos guardados correctamente.')
      return true
    } catch (requestError) {
      setError(requestError.message)
      return false
    } finally {
      setBusy(false)
    }
  }

  async function reenviarVerificacion() {
    if (!user) return
    setBusy(true)
    setError('')
    try {
      await sendEmailVerification(user)
      const currentProfile = await syncAccount(user)
      showToast(currentProfile
        ? 'Correo verificado. Sesión iniciada correctamente.'
        : 'Correo de verificación enviado.')
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
    } finally {
      setBusy(false)
    }
  }

  async function comprobarVerificacion() {
    if (!user) return
    setBusy(true)
    setError('')
    try {
      await reload(user)
      const refreshedUser = auth?.currentUser ?? user
      setUser(refreshedUser)
      if (!refreshedUser.emailVerified) {
        setError('El correo todavía no aparece como verificado. Revisa el enlace y vuelve a intentarlo.')
        return
      }
      await refreshedUser.getIdToken(true)
      await syncAccount(refreshedUser)
      showToast('Correo verificado. Sesión iniciada correctamente.')
    } catch (authError) {
      const message = firebaseErrorMessage(authError)
      setError(message)
      showToast(message, 'bad')
    } finally {
      setBusy(false)
    }
  }

  if (user && profile) {
    if (profile.rol === 'ADMIN') {
      return (
        <BarberApp
          authError={error}
          onLogout={logout}
          onThemeChange={() => setTheme((currentTheme) => currentTheme === 'dark' ? 'light' : 'dark')}
          profile={profile}
        />
      )
    }

    if (!profileVerified) {
      return (
        <VerificarPerfil
          busy={busy}
          error={error}
          onLogout={logout}
          onSave={guardarPerfilCliente}
          onThemeChange={() => setTheme((currentTheme) => currentTheme === 'dark' ? 'light' : 'dark')}
          profile={profile}
          theme={theme}
          user={user}
        />
      )
    }

    return (
      <ClientApp
        authError={error}
        onLogout={logout}
        onSaveProfile={guardarPerfilCliente}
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
        ) : user && verificationPending ? (
          <section aria-labelledby="verification-title" className="card account-panel">
            <div>
              <p className="eyebrow">VERIFICA TU CUENTA</p>
              <h2 id="verification-title">Revisa tu correo</h2>
              <p className="account-email">{user.email}</p>
              <p>Necesitas verificar el correo antes de acceder a las funciones de la aplicación.</p>
            </div>
            {error && <p className="err" role="alert">{error}</p>}
            <button className="btn p" disabled={busy} onClick={reenviarVerificacion} type="button">
              {busy ? 'Enviando...' : 'Reenviar correo de verificación'}
            </button>
            <button className="btn" disabled={busy} onClick={comprobarVerificacion} type="button">
              Ya he verificado mi correo
            </button>
            <button className="btn" disabled={busy} onClick={logout} type="button">
              Cerrar sesión
            </button>
          </section>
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
              <h2 id="account-title">{error ? 'No se pudo completar el acceso' : 'Sesión iniciada'}</h2>
              {!error && <p className="account-email">Sincronizando tu perfil con el backend...</p>}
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
                  <div className="register-phone">
                    <label className="lb" htmlFor="telefono">Teléfono</label>
                    <input
                      autoComplete="tel"
                      aria-describedby={fieldErrors.telefono ? 'e-telefono' : undefined}
                      aria-invalid={Boolean(fieldErrors.telefono)}
                      className="in"
                      id="telefono"
                      inputMode="tel"
                      maxLength={20}
                      onChange={(event) => {
                        setTelefono(event.target.value)
                        clearFieldError('telefono')
                      }}
                      pattern="\+?[0-9][0-9 ()-]{6,19}"
                      placeholder="+34 600 000 000"
                      type="tel"
                      value={telefono}
                    />
                    {fieldErrors.telefono && <p className="msg" id="e-telefono">{fieldErrors.telefono}</p>}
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
