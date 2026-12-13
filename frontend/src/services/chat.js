import { apiRequest } from './api'

export function enviarMensajeChat(mensajes) {
  return apiRequest('/api/chat/mensajes', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ mensajes }),
  })
}
