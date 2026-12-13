import { auth } from './firebase'

const apiUrl = (import.meta.env.VITE_API_URL || 'http://localhost:8080').replace(/\/+$/, '')

export async function apiRequest(path, options = {}, user = auth?.currentUser) {
  if (!user) {
    throw new Error('Inicia sesión para continuar.')
  }

  const idToken = await user.getIdToken()
  const response = await fetch(`${apiUrl}${path}`, {
    ...options,
    headers: {
      ...options.headers,
      Authorization: `Bearer ${idToken}`,
    },
  })

  const result = response.headers.get('content-type')?.includes('application/json')
    ? await response.json()
    : null

  if (!response.ok) {
    const error = new Error(result?.mensaje || `Error del servidor (${response.status}).`)
    error.status = response.status
    error.data = result
    throw error
  }

  return result
}
