import { apiRequest } from './api'

export function consultarCitasAdmin(fecha) {
  return apiRequest(`/api/admin/citas?fecha=${encodeURIComponent(fecha)}`)
}

export function crearCitaAdmin(usuarioId, fecha, horaInicio) {
  return apiRequest('/api/admin/citas', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ usuarioId, fecha, horaInicio }),
  })
}

export function cancelarCitaAdmin(id) {
  return apiRequest(`/api/admin/citas/${encodeURIComponent(id)}/cancelacion`, {
    method: 'PATCH',
  })
}

export function consultarBloqueosAdmin(desde, hasta) {
  const params = new URLSearchParams({ desde, hasta })
  return apiRequest(`/api/admin/agenda/bloqueos?${params}`)
}

export function desbloquearDiaAdmin(fecha) {
  return apiRequest(`/api/admin/agenda/dias-bloqueados/${encodeURIComponent(fecha)}`, {
    method: 'DELETE',
  })
}

export function bloquearHorarioAdmin(fecha, horaInicio, horaFin, motivo) {
  return apiRequest('/api/admin/agenda/bloqueos-horarios', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ fecha, horaInicio, horaFin, motivo }),
  })
}

export function desbloquearHorarioAdmin(id) {
  return apiRequest(`/api/admin/agenda/bloqueos-horarios/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}

export function importarPlantillaAdmin(file) {
  const formData = new FormData()
  formData.append('archivo', file)
  return apiRequest('/api/admin/agenda/plantillas-mensuales', {
    method: 'POST',
    body: formData,
  })
}

export function consultarUsuariosAdmin({
  page = 0,
  size = 10,
  search = '',
  estado,
} = {}) {
  const params = new URLSearchParams({ page: String(page), size: String(size), search })
  if (estado) params.set('estado', estado)
  return apiRequest(`/api/admin/usuarios?${params}`)
}

export function consultarEstadisticasAdmin(periodo) {
  return apiRequest(`/api/admin/estadisticas?periodo=${encodeURIComponent(periodo)}`)
}

export function consultarCitasClienteAdmin(id) {
  return apiRequest(`/api/admin/usuarios/${encodeURIComponent(id)}/citas`)
}

export function desactivarUsuarioAdmin(id) {
  return apiRequest(`/api/admin/usuarios/${encodeURIComponent(id)}/desactivacion`, {
    method: 'PATCH',
  })
}

export function reactivarUsuarioAdmin(id) {
  return apiRequest(`/api/admin/usuarios/${encodeURIComponent(id)}/reactivacion`, {
    method: 'PATCH',
  })
}

export function eliminarUsuarioAdmin(id) {
  return apiRequest(`/api/admin/usuarios/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  })
}
