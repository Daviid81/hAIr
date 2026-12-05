# API de citas para el cliente

Todas estas rutas requieren un ID token válido de Firebase en `Authorization: Bearer <token>`. El backend obtiene el `usuario_id` del principal autenticado; no acepta un ID de cliente enviado en el cuerpo o la URL.

## Disponibilidad

### `GET /api/citas/disponibilidad?mes=AAAA-MM`

Devuelve las fechas del mes que tienen al menos un hueco libre:

```json
["2030-06-03", "2030-06-04", "2030-06-08"]
```

El calendario usa este resultado para colorear los días disponibles.

### `GET /api/citas/disponibilidad/{fecha}`

Devuelve horas locales de inicio disponibles para esa fecha:

```json
["10:00:00", "10:40:00", "11:20:00"]
```

El horario es fijo en `Europe/Madrid`: 10:00–13:20 y 15:30–19:30, con turnos de 40 minutos. Se descartan huecos pasados, citas solapadas `CONFIRMADA` y bloqueos horarios solapados; las citas `CANCELADA` no ocupan hueco. Un día en `dia_bloqueado` queda cerrado. Sábados y domingos permanecen cerrados si no existe `archivo_bloqueo` para el mes; con plantilla, se abren salvo que el día esté bloqueado.

## Citas propias

### `GET /api/citas/mias`

Devuelve la próxima cita futura `CONFIRMADA` en `actual` y las citas pasadas o canceladas en `historial`:

```json
{
  "actual": {
    "id": 31,
    "inicio": "2030-06-03T10:00:00+02:00",
    "fin": "2030-06-03T10:40:00+02:00",
    "estado": "CONFIRMADA",
    "cancelable": true,
    "limiteCancelacion": "2030-06-01T23:59:59.999999999+02:00"
  },
  "historial": []
}
```

`actual` puede ser `null`. Los timestamps incluyen el offset de Madrid aplicable a esa fecha.

### `POST /api/citas`

Solicita un hueco; el backend vuelve a comprobar disponibilidad dentro de una transacción:

```json
{"fecha":"2030-06-03","hora":"10:00"}
```

Responde `201 Created` con la cita confirmada. Si el hueco ya no está libre o el cliente ya tiene una cita futura confirmada, responde `409 Conflict`.

### `PATCH /api/citas/{id}/cancelacion`

Cancela únicamente una cita propia confirmada y dentro del límite de las 23:59 del penúltimo día anterior a la cita. La fila no se borra: su estado pasa a `CANCELADA`, por lo que permanece en el historial y deja de ocupar el hueco.
