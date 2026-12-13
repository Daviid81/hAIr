# API de citas para el cliente

Todas estas rutas requieren un ID token válido de Firebase en `Authorization: Bearer <token>`. El backend obtiene el `usuario_id` del principal autenticado; no acepta un ID de cliente enviado en el cuerpo o la URL.

## Perfil

### `PATCH /api/auth/me`

Guarda nombre, apellidos y teléfono del usuario autenticado:

```json
{"nombre":"Ana","apellidos":"García López","telefono":"+34 600 000 000"}
```

El frontend solo solicita completar el perfil al iniciar sesión si el nombre, los apellidos o el teléfono faltan o no son válidos. El cliente también puede editar esos campos desde su perfil. La ruta permite a una cuenta `PENDIENTE` completar su perfil antes de verificar el correo; no permite consultar ni modificar el perfil de otra cuenta.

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

## Chat de IA

### `POST /api/chat/mensajes`

Requiere el mismo token de Firebase del cliente. El backend usa el usuario autenticado para consultar su próxima cita y su historial; no acepta un ID de usuario en el mensaje. La conversación admite hasta los 10 mensajes más recientes, con un máximo de 1000 caracteres por mensaje:

```json
{
  "mensajes": [
    {"rol":"USER","texto":"¿Cuándo es mi próxima cita?"},
    {"rol":"ASSISTANT","texto":"Voy a comprobarlo."},
    {"rol":"USER","texto":"¿Y se puede cancelar?"}
  ]
}
```

La respuesta contiene `respuesta`, `huecos` y `confirmacionPendiente`. La IA recibe fechas, horas y estado de cancelabilidad, nunca IDs de citas ni datos de perfil. Si propone reservar o cancelar, el frontend muestra una tarjeta de confirmación; solo tras aceptarla ejecuta `POST /api/citas` o `PATCH /api/citas/{id}/cancelacion`. Para cancelar, la interfaz vuelve a resolver la fecha y hora contra la cita actual del usuario antes de usar su ID interno; el backend vuelve a validar propiedad y plazo. Los límites de Gemini, tiempos de espera y errores del proveedor se informan por separado. Para habilitar Gemini, configura `GEMINI_API_KEY` en el entorno del backend; `GEMINI_TIMEOUT_SECONDS` ajusta el máximo de espera por llamada y por defecto es 90 segundos.

### `POST /api/citas`

Solicita un hueco; el backend vuelve a comprobar disponibilidad dentro de una transacción:

```json
{"fecha":"2030-06-03","hora":"10:00"}
```

Responde `201 Created` con la cita confirmada. Si el hueco ya no está libre o el cliente ya tiene una cita futura confirmada, responde `409 Conflict`.

### `PATCH /api/citas/{id}/cancelacion`

Cancela únicamente una cita propia confirmada y dentro del límite de las 23:59 del penúltimo día anterior a la cita. La fila no se borra: su estado pasa a `CANCELADA`, por lo que permanece en el historial y deja de ocupar el hueco.

## Administración

Todas las rutas `/api/admin/**` requieren un ID token válido de Firebase cuyo usuario tenga el rol `ADMIN`. El rol procede de los datos de usuario del backend; no se concede por coincidencia del correo.

### Citas

| Método y ruta | Función |
|---|---|
| `GET /api/admin/citas?fecha=AAAA-MM-DD&estado=CONFIRMADA` | Consulta citas del día; `estado` es opcional. |
| `POST /api/admin/citas` | Crea una cita para un usuario activo. El cuerpo usa `usuarioId`, `fecha` y `horaInicio`. Responde `201`. |
| `PATCH /api/admin/citas/{id}/cancelacion` | Cancela una cita confirmada. |

### Bloqueos de agenda

| Método y ruta | Función |
|---|---|
| `GET /api/admin/agenda/bloqueos?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` | Consulta días y horarios bloqueados dentro del rango. |
| `POST /api/admin/agenda/dias-bloqueados` | Crea un cierre diario. Cuerpo: `{"fecha":"2030-06-03","motivo":"Festivo"}`. Responde `201` e incluye `citasCanceladas`. |
| `DELETE /api/admin/agenda/dias-bloqueados/{fecha}` | Elimina el cierre diario. Responde `204`. |
| `POST /api/admin/agenda/bloqueos-horarios` | Crea un bloqueo horario. Cuerpo: `{"fecha":"2030-06-03","horaInicio":"10:00","horaFin":"11:20","motivo":"Descanso"}`. Responde `201` e incluye `citasCanceladas`. |
| `DELETE /api/admin/agenda/bloqueos-horarios/{id}` | Elimina el bloqueo horario. Responde `204`. |
| `POST /api/admin/agenda/plantillas-mensuales` | Recibe `multipart/form-data` con el campo `archivo` (.xlsx). La hoja `Cierres` debe contener una fila por día del mes y una `X` en los días que se cierran. Sustituye los cierres diarios del mes, cancela las citas afectadas y conserva el archivo con su hash. |

Las respuestas de creación de bloqueos y de importación de plantillas incluyen `citasCanceladasDetalle`: una lista con el nombre, apellidos, fecha y hora de cada cita cancelada.

Los cambios de bloqueo y las cancelaciones solapadas se coordinan transaccionalmente con las reservas mediante el protocolo descrito en [contrato de citas y bloqueos](./contrato-citas-bloqueos.md). Las cancelaciones administrativas envían un correo en español tras el commit, siempre que se configure SMTP. La aplicación no envía correo antes de que la transacción se confirme.

Para habilitar los avisos, configura `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `SPRING_MAIL_FROM` y `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH` en el entorno del backend. Firebase Authentication utiliza el idioma español para sus correos de verificación.

### Usuarios

| Método y ruta | Función |
|---|---|
| `PATCH /api/admin/usuarios/{id}/desactivacion` | Desactiva lógicamente a un usuario y libera su reserva de correo activa. No puede desactivarse a sí mismo. |
| `PATCH /api/admin/usuarios/{id}/reactivacion` | Reactiva como `PENDIENTE`; el usuario debe completar de nuevo la verificación correspondiente. |
| `DELETE /api/admin/usuarios/{id}` | Encola una eliminación de Firebase y responde `202` con el ID y estado `PENDIENTE`. No elimina Firebase dentro de la petición HTTP. |
| `GET /api/admin/usuarios?page=0&size=10&search=ana&estado=ACTIVO` | Devuelve una página de clientes desde la base de datos. `page` empieza en 0, `size` admite 1–100, `search` busca en nombre, apellidos, correo y teléfono; `estado` es opcional. Responde con `content`, `page`, `size`, `totalElements` y `totalPages`. |
| `GET /api/admin/usuarios/{id}/citas` | Devuelve la próxima cita confirmada en `actual` y las citas restantes, incluidas las canceladas, en `historial`. Solo admite IDs de clientes. |
| `GET /api/admin/estadisticas?periodo=mes` | Devuelve ingresos estimados, crecimiento de la base de usuarios frente al inicio del período y citas completadas por mes. `periodo` admite `mes`, `trimestre` o `ano`. |

La eliminación se procesa de forma asíncrona con leases y reintentos; las cuentas con eliminación en curso dejan de aparecer en la lista. Tras completarse, la fila MySQL se anonimiza y las citas históricas se conservan. Los ingresos estimados consideran cada cita `CONFIRMADA` del período seleccionado a 7 €; las citas completadas se calculan como confirmadas con fecha de inicio pasada.
