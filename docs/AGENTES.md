# Contexto para agentes

## Flujo de citas del cliente

- La rama de trabajo del cliente integra React con la API Spring Boot; Firebase Authentication sigue siendo la identidad de sesión. Las rutas `/api/citas/**` usan `UsuarioAutenticado` y deben consultar/modificar únicamente citas de ese usuario.
- El acceso a MySQL usa JDBC con SQL explícito (`DataSource`, `Connection`, `PreparedStatement` y los DAO existentes basados en `JdbcTemplate`). No añadir JPA ni Hibernate.
- Las razones de cada lectura y escritura SQL deben quedar explicadas junto a las operaciones de `CitasDao`: consultar cierres/plantillas para decidir apertura; consultar `CONFIRMADA` y bloqueos para no ofrecer solapes; ignorar `CANCELADA`; escribir una cita de 40 minutos; y cambiar a `CANCELADA` en vez de borrar para conservar historial.
- Todas las decisiones de fecha y hora se calculan con `Europe/Madrid`. El horario es 10:00–13:20 y 15:30–19:30, en huecos de 40 minutos. Los fines de semana requieren archivo mensual importado y quedan cerrados si su fecha aparece en `dia_bloqueado`.
- El flujo productivo de `/api/citas/**` usa `CitaService` y `CitaDao`: valida de nuevo el hueco y la cita activa dentro de una transacción, coordinando escritores mediante `agenda_dia_lock`. Mantén las clases alternativas hasta demostrar que no se utilizan.
- El chat no está conectado a IA; la interfaz debe mantener el aviso de mantenimiento hasta que exista una tarea separada para implementarlo.

Los contratos HTTP vigentes están en [`endpoints.md`](./endpoints.md). No almacenar credenciales de Firebase, MySQL ni secretos en el repositorio; usar variables de entorno.

## Validación y ejecución del flujo de cliente

- Antes de la prueba manual, compilar el backend sin ejecutar pruebas con `.\mvnw.cmd -DskipTests compile` desde `backend`; validar el frontend desde `frontend` con `npm.cmd run lint` y `npm.cmd run build`.
- El esquema completo está definido en `database/schema.sql` (versión 3). La migración 003 retira las tablas sin flujo activo `confirmacion_pendiente` y `estadistica_citas`; para bases existentes, las migraciones se aplican manualmente tras una copia de seguridad. `iniciar-proyecto.bat` instala el esquema automáticamente solo si falta la base `hAIr`; Spring SQL init permanece desactivado.
- Mantener la lectura/escritura del flujo en `CitasDao` mediante JDBC puro y el usuario de cada operación derivado del principal autenticado de Firebase, no de parámetros enviados por el cliente.
- No habilitar interacción con el chatbot como parte del flujo de citas; su estado sigue siendo mantenimiento.
