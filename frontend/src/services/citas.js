import { apiRequest } from './api'

export function consultarDiasDisponibles(mes) {
  return apiRequest(`/api/citas/disponibilidad?mes=${encodeURIComponent(mes)}`)
}

export function consultarHuecosDisponibles(fecha) {
  return apiRequest(`/api/citas/disponibilidad/${encodeURIComponent(fecha)}`)
}

export function consultarMisCitas() {
  return apiRequest('/api/citas/mias')
}

export function reservarCita(fecha, hora) {
  return apiRequest('/api/citas', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ fecha, hora }),
  })
}

export function cancelarCita(id) {
  return apiRequest(`/api/citas/${encodeURIComponent(id)}/cancelacion`, {
    method: 'PATCH',
  })
}
