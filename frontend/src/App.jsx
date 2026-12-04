import { useEffect, useState } from 'react'
import './App.css'

const apiUrl = import.meta.env.VITE_API_URL || 'http://localhost:8080'
const googleClientId = import.meta.env.VITE_GOOGLE_CLIENT_ID

async function authenticate(endpoint, body, setLoading, setError, setUsuario) {
  setLoading(true)
  setError('')

  try {
    const response = await fetch(`${apiUrl}/api/auth/${endpoint}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    })
    const result = await response.json().catch(() => null)

    if (!response.ok) {
      throw new Error(result?.message || 'No se pudo iniciar sesión.')
    }
    if (!result?.token || !result.usuario) {
      throw new Error('El backend devolvió una respuesta de inicio de sesión no válida.')
    }

    sessionStorage.setItem('hair-token', result.token)
    setUsuario(result.usuario)
  } catch (error) {
    console.error('Error de autenticación:', error)
    setError(error instanceof Error ? error.message : 'No se pudo conectar con el backend.')
  } finally {
    setLoading(false)
  }
}

function App() {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState('')
  const [usuario, setUsuario] = useState(null)
  const [darkTheme, setDarkTheme] = useState(false)

  useEffect(() => {
    document.documentElement.dataset.theme = darkTheme ? 'dark' : 'light'
  }, [darkTheme])

  useEffect(() => {
    const token = sessionStorage.getItem('hair-token')
    if (!token) return

    fetch(`${apiUrl}/api/auth/me`, {
      headers: { Authorization: `Bearer ${token}` },
    })
      .then(async (response) => {
        const result = await response.json().catch(() => null)
        if (response.status === 401) {
          sessionStorage.removeItem('hair-token')
          throw new Error('Tu sesión ha caducado. Inicia sesión de nuevo.')
        }
        if (!response.ok || !result) {
          throw new Error(result?.message || 'No se pudo comprobar la sesión.')
        }
        setUsuario(result)
      })
      .catch((sessionError) => {
        console.error('Error al comprobar la sesión:', sessionError)
        setError(sessionError instanceof Error
          ? sessionError.message
          : 'No se pudo comprobar la sesión.')
      })
  }, [])

  useEffect(() => {
    if (!googleClientId) return undefined

    let cancelled = false
    const initializeGoogle = () => {
      if (cancelled || !window.google?.accounts?.id) return

      window.google.accounts.id.initialize({
        client_id: googleClientId,
        callback: ({ credential }) => {
          if (credential) {
            authenticate(
              'google',
              { credential },
              setLoading,
              setError,
              setUsuario,
            )
          } else {
            setError('Google no devolvió una credencial válida.')
          }
        },
      })

      const container = document.getElementById('google-button')
      if (container) {
        container.replaceChildren()
        window.google.accounts.id.renderButton(container, {
          theme: 'outline',
          size: 'large',
          text: 'continue_with',
          shape: 'rectangular',
          width: Math.min(360, container.clientWidth),
        })
      }
    }
    const handleGoogleScriptError = () => {
      setError('No se pudo cargar el inicio de sesión de Google.')
    }

    let script = document.querySelector('script[data-google-identity]')
    if (!script) {
      script = document.createElement('script')
      script.src = 'https://accounts.google.com/gsi/client'
      script.async = true
      script.defer = true
      script.dataset.googleIdentity = 'true'
      document.head.appendChild(script)
    }

    if (window.google?.accounts?.id) {
      initializeGoogle()
    } else {
      script.addEventListener('load', initializeGoogle, { once: true })
      script.addEventListener('error', handleGoogleScriptError, { once: true })
    }

    return () => {
      cancelled = true
      script?.removeEventListener('load', initializeGoogle)
      script?.removeEventListener('error', handleGoogleScriptError)
    }
  }, [])

  function handleSubmit(event) {
    event.preventDefault()
    setError('')

    const normalizedEmail = email.trim()
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(normalizedEmail)) {
      setError('Escribe un correo electrónico válido.')
      return
    }
    if (!password) {
      setError('Escribe tu contraseña.')
      return
    }

    authenticate(
      'login',
      { email: normalizedEmail, password },
      setLoading,
      setError,
      setUsuario,
    )
  }

  function logout() {
    sessionStorage.removeItem('hair-token')
    setUsuario(null)
    setPassword('')
    setError('')
  }

  return (
    <div className="page">
      <header className="toolbar">
        <button
          className="theme-button"
          type="button"
          aria-label="Cambiar tema"
          onClick={() => setDarkTheme((current) => !current)}
        >
          ◐
        </button>
      </header>

      <main className="login-main">
        <section className="brand" aria-labelledby="page-title">
          <div className="brand-logo" aria-hidden="true">✂</div>
          <h1 id="page-title">hAIr</h1>
          <p>Inicia sesión para reservar tu cita</p>
        </section>

        {usuario ? (
          <section className="login-card signed-in" aria-live="polite">
            <h2>¡Hola, {usuario.nombre}!</h2>
            <p>Has iniciado sesión como {usuario.email}.</p>
            <button className="button button-primary" type="button" onClick={logout}>
              Cerrar sesión
            </button>
          </section>
        ) : (
          <>
            <form className="login-card" onSubmit={handleSubmit} noValidate>
              <div className="field">
                <label htmlFor="email">Correo electrónico</label>
                <input
                  id="email"
                  type="email"
                  autoComplete="email"
                  inputMode="email"
                  placeholder="tucorreo@ejemplo.com"
                  value={email}
                  onChange={(event) => setEmail(event.target.value)}
                  disabled={loading}
                />
              </div>

              <div className="field">
                <label htmlFor="password">Contraseña</label>
                <div className="password-field">
                  <input
                    id="password"
                    type={showPassword ? 'text' : 'password'}
                    autoComplete="current-password"
                    placeholder="Tu contraseña"
                    value={password}
                    onChange={(event) => setPassword(event.target.value)}
                    disabled={loading}
                  />
                  <button
                    className="show-password"
                    type="button"
                    aria-label={showPassword ? 'Ocultar contraseña' : 'Mostrar contraseña'}
                    aria-pressed={showPassword}
                    onClick={() => setShowPassword((current) => !current)}
                  >
                    {showPassword ? 'Ocultar' : 'Ver'}
                  </button>
                </div>
              </div>

              {error && <p className="error-message" role="alert">{error}</p>}

              <button className="button button-primary" type="submit" disabled={loading}>
                {loading ? 'Iniciando sesión…' : 'Iniciar sesión'}
              </button>

              <div className="separator" aria-hidden="true">o</div>

              {googleClientId ? (
                <div
                  id="google-button"
                  className={`google-button${loading ? ' is-disabled' : ''}`}
                  aria-disabled={loading}
                />
              ) : (
                <>
                  <button className="button google-unconfigured" type="button" disabled>
                    Continuar con Google
                  </button>
                  <p className="config-hint">
                    Configura VITE_GOOGLE_CLIENT_ID en frontend/.env para habilitar Google.
                  </p>
                </>
              )}
            </form>

            <p className="register-note">
              ¿No tienes cuenta? Al continuar con Google se creará automáticamente.
            </p>
          </>
        )}
      </main>
    </div>
  )
}

export default App
