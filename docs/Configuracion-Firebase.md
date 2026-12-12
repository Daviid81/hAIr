# Configuración de Firebase Authentication

## 1. Crear y configurar el proyecto

1. Abre [Firebase Console](https://console.firebase.google.com/) e inicia sesión con la cuenta del equipo.
2. Selecciona **Añadir proyecto**, asigna un nombre y completa la creación.
3. En **Authentication > Sign-in method**, habilita:
   - **Correo electrónico/contraseña**.
   - **Google** y selecciona un correo de asistencia del proyecto.
4. En **Authentication > Settings > Authorized domains**, comprueba que estén `localhost` y el dominio real de producción. Añade el dominio de producción cuando exista.
5. En **Project settings > General > Your apps**, registra una aplicación web (`</>`). Copia la configuración web; se usará en el `.env.local` del frontend.

La clave API y el resto de la configuración web se entregan al navegador. No son las credenciales de administrador. No pongas nunca la clave privada de una cuenta de servicio en el frontend.

## 2. Configurar Firebase Admin en Spring Boot

1. En Firebase Console abre **Project settings > Service accounts** y confirma el **Project ID**.
2. Para desarrollo local, genera una clave privada nueva para el servicio Firebase Admin SDK y guárdala fuera del repositorio. Limita el acceso al archivo y no lo envíes por correo/chat ni lo subas a Git.
3. Copia `backend/.env.example` a `backend/.env` y rellena:
   - `FIREBASE_PROJECT_ID`: el Project ID exacto.
   - `GOOGLE_APPLICATION_CREDENTIALS`: ruta absoluta al JSON descargado.
   - `FIREBASE_ADMIN_UID`: UID exacto de Firebase autorizado como administrador. Si está vacío, nadie recibe el rol `ADMIN`.
   - `SPRING_DATASOURCE_*`: conexión MySQL local.
   - `APP_CORS_ALLOWED_ORIGINS`: origen donde Vite sirve el frontend (por defecto `http://localhost:5173`).
4. El backend usa `GoogleCredentials.getApplicationDefault()` y verifica cada ID token con Firebase Admin, incluyendo su revocación. En producción, prefiere una identidad de servicio administrada por la plataforma (Application Default Credentials) en vez de distribuir un JSON. Configura allí `FIREBASE_PROJECT_ID` y los `SPRING_DATASOURCE_*` como secretos/variables del servicio.

El backend crea o resuelve el usuario local al recibir una petición autorizada. Su identidad se guarda en `usuario.firebase_uid`; no almacena contraseñas ni tokens propios. Un correo ya vinculado a otro UID se rechaza, no se enlaza automáticamente. Las cuentas nuevas permanecen en estado `PENDIENTE` hasta que Firebase indique `email_verified=true`; no se concede acceso normal mientras sigan pendientes.

El backend concede permisos administrativos solo cuando el UID verificado del token coincide exactamente con `FIREBASE_ADMIN_UID`. El rol almacenado en MySQL no basta por sí solo para conceder esos permisos.

## 3. Configurar el frontend

1. Copia `frontend/.env.example` a `frontend/.env.local`.
2. Copia los valores de la app web registrada en el paso 1 a `VITE_FIREBASE_API_KEY`, `VITE_FIREBASE_AUTH_DOMAIN`, `VITE_FIREBASE_PROJECT_ID`, `VITE_FIREBASE_STORAGE_BUCKET`, `VITE_FIREBASE_MESSAGING_SENDER_ID` y `VITE_FIREBASE_APP_ID`.
3. Configura `VITE_API_URL` con la URL del backend (localmente `http://localhost:8080`).
4. Reinicia Vite después de cambiar variables `VITE_*`; Vite las carga al iniciar y las incorpora al bundle.

Firebase SDK ejecuta el registro e inicio de sesión Email/Password y el popup de Google en el navegador. El frontend nunca envía la contraseña a Spring. En cada petición protegida, `frontend/src/services/api.js` obtiene el ID token actual y lo envía en `Authorization: Bearer <idToken>`. El filtro Spring verifica el token y sincroniza el usuario en MySQL.

## 4. Instalación manual del esquema

Para una instalación nueva, ejecuta manualmente `database/schema.sql` una sola vez con una cuenta MySQL autorizada para crear la base y sus tablas. El script crea la base `hAIr`, sus tablas InnoDB y registra la versión inicial en `schema_version`. No lo ejecutes sobre una base existente ni lo vuelvas a ejecutar como mecanismo de actualización.

Spring Boot tiene desactivada la inicialización SQL automática (`spring.sql.init.mode=never`): iniciar el backend no crea ni modifica tablas. Las futuras modificaciones del esquema deben prepararse como scripts SQL versionados y ejecutarse de forma manual, siguiendo el procedimiento que apruebe el equipo.

La columna `usuario.firebase_uid` es única y usa comparación binaria. Los correos se comparan exactamente, sin normalización; los registros `INACTIVO` conservan el correo histórico y pueden coexistir con un registro nuevo. `reserva_correo` conserva la clave de idempotencia única por usuario y `correo_reserva_activa` vincula correo, reserva y usuario mediante claves foráneas compuestas. `AuthService` mantiene la reserva activa durante la sincronización del usuario: una repetición con el mismo UID es idempotente y una reserva `ERROR` conserva el correo durante su plazo de siete días. La expiración no libera el correo automáticamente. Si el usuario cambia su correo en Firebase y el backend confirma correctamente el nuevo correo, puede liberarse explícitamente la reserva anterior, incluso si estaba en estado `ERROR`; esa liberación resuelve el cambio de identidad y no es una liberación automática por expiración. La activación confirmada tras verificar el correo también libera explícitamente la reserva. El esquema define además `agenda_dia_lock` por fecha; no hay todavía un DAO de esa tabla.

## 5. Comprobación local

1. Inicia MySQL y confirma que exista la base `hAIr`.
2. Ejecuta `iniciar-backed.bat` y `iniciar-frontend.bat`, o usa las instrucciones de [`Configurar-ordenador.md`](./Configurar-ordenador.md).
3. Abre `http://localhost:5173` y crea una cuenta con correo/contraseña. El frontend solicita el envío del correo de verificación y sincroniza la identidad con `GET /api/auth/me`; el backend crea el usuario y mantiene la reserva de correo. Mientras Firebase indique `email_verified=false`, el usuario queda `PENDIENTE` y las rutas protegidas responden `403`.
4. Verifica el correo desde el mensaje de Firebase y vuelve a la aplicación. Usa **Ya verifiqué mi correo** para recargar el usuario y su ID token; el frontend vuelve a sincronizar con `GET /api/auth/me`. Cuando la verificación está confirmada y no hay conflicto de correo, el backend activa el usuario y libera la reserva.
5. Cierra sesión y prueba el inicio de sesión con email y **Continuar con Google**. Las cuentas existentes de Firebase se sincronizan al autenticarse; el backend sigue aplicando el estado y la reserva de correo.
6. Comprueba el usuario en MySQL:

   ```sql
   SELECT firebase_uid, nombre, apellidos, email, rol, estado
   FROM hAIr.usuario
   WHERE firebase_uid = 'uid-de-firebase';
   ```

7. En el navegador, `/api/auth/me` debe responder `200` con un ID token válido de un usuario activo y verificado, `403` para un usuario pendiente o inactivo, y `401` sin token o con un token inválido. Un correo que ya esté reservado por otra identidad produce `409`. Si falla la verificación o una operación JDBC, revisa la consola del backend: los errores de token se registran como advertencias y los errores de persistencia incluyen la excepción original.

Para producción, configura en el proveedor de despliegue las variables equivalentes, el origen CORS real (`APP_CORS_ALLOWED_ORIGINS`), los dominios autorizados de Firebase y las credenciales administradas. No publiques los archivos `.env`, claves de servicio ni copias de seguridad de la base.
