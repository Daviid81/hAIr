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
   - `SPRING_DATASOURCE_*`: conexión MySQL local.
   - `APP_CORS_ALLOWED_ORIGINS`: origen donde Vite sirve el frontend (por defecto `http://localhost:5173`).
4. El backend usa `GoogleCredentials.getApplicationDefault()` y verifica cada ID token con Firebase Admin, incluyendo su revocación. En producción, prefiere una identidad de servicio administrada por la plataforma (Application Default Credentials) en vez de distribuir un JSON. Configura allí `FIREBASE_PROJECT_ID` y los `SPRING_DATASOURCE_*` como secretos/variables del servicio.

El backend crea o resuelve el usuario local al recibir una petición autorizada. Su identidad se guarda en `usuario.firebase_uid`; no almacena contraseñas ni tokens propios. Un correo ya vinculado a otro UID se rechaza, no se enlaza automáticamente. Las cuentas nuevas permanecen en estado `PENDIENTE` hasta que Firebase indique `email_verified=true`; no se concede acceso normal mientras sigan pendientes.

## 3. Configurar el frontend

1. Copia `frontend/.env.example` a `frontend/.env.local`.
2. Copia los valores de la app web registrada en el paso 1 a `VITE_FIREBASE_API_KEY`, `VITE_FIREBASE_AUTH_DOMAIN`, `VITE_FIREBASE_PROJECT_ID`, `VITE_FIREBASE_STORAGE_BUCKET`, `VITE_FIREBASE_MESSAGING_SENDER_ID` y `VITE_FIREBASE_APP_ID`.
3. Configura `VITE_API_URL` con la URL del backend (localmente `http://localhost:8080`).
4. Reinicia Vite después de cambiar variables `VITE_*`; Vite las carga al iniciar y las incorpora al bundle.

Firebase SDK ejecuta el registro e inicio de sesión Email/Password y el popup de Google en el navegador. El frontend nunca envía la contraseña a Spring. En cada petición protegida, `frontend/src/services/api.js` obtiene el ID token actual y lo envía en `Authorization: Bearer <idToken>`. El filtro Spring verifica el token y sincroniza el usuario en MySQL.

## 4. Instalación manual del esquema

Para una instalación nueva, ejecuta manualmente `database/schema.sql` una sola vez con una cuenta MySQL autorizada para crear la base y sus tablas. El script crea la base `hAIr`, sus tablas InnoDB y registra la versión inicial en `schema_version`. No lo ejecutes sobre una base existente ni lo vuelvas a ejecutar como mecanismo de actualización.

Spring Boot tiene desactivada la inicialización SQL automática (`spring.sql.init.mode=never`): iniciar el backend no crea ni modifica tablas. Las futuras modificaciones del esquema deben prepararse como scripts SQL versionados y ejecutarse de forma manual, siguiendo el procedimiento que apruebe el equipo.

La columna `usuario.firebase_uid` es única y usa comparación binaria. Los correos se comparan exactamente, sin normalización; los registros `INACTIVO` conservan el correo histórico y pueden coexistir con un registro nuevo. `reserva_correo` conserva la clave de idempotencia única por usuario y `correo_reserva_activa` vincula correo, reserva y usuario mediante claves foráneas compuestas. `ReservaCorreoDao` implementa reserva, marcado de error y liberación, pero aún no está integrado en el flujo de registro de `AuthService`; cada reserva requiere que el usuario local ya exista. El esquema también define `agenda_dia_lock` por fecha; no hay todavía un DAO de esa tabla.

## 5. Comprobación local

1. Inicia MySQL y confirma que exista la base `hAIr`.
2. Ejecuta `iniciar-backed.bat` y `iniciar-frontend.bat`, o usa las instrucciones de [`Configurar-ordenador.md`](./Configurar-ordenador.md).
3. Abre `http://localhost:5173`, crea una cuenta con correo/contraseña. Al terminar el registro, el frontend obtiene el ID token y llama a `GET /api/auth/me`; el filtro verifica el token y crea el usuario en MySQL si aún no existe.
4. Cierra sesión y prueba el inicio de sesión con email y **Continuar con Google**. Las cuentas creadas previamente en Firebase se sincronizan en su primer inicio de sesión.
5. Comprueba el usuario en MySQL:

   ```sql
   SELECT firebase_uid, nombre, apellidos, email, rol, estado
   FROM hAIr.usuario
   WHERE email = 'correo-de-prueba@example.com';
   ```

6. En el navegador, una petición a `/api/auth/me` debe recibir `200` al incluir un ID token válido; sin token debe recibir `401`. Si falla la verificación o el `INSERT`, revisa la consola del backend: los errores de token se registran como advertencias y los errores JDBC incluyen la excepción original.

Para producción, configura en el proveedor de despliegue las variables equivalentes, el origen CORS real (`APP_CORS_ALLOWED_ORIGINS`), los dominios autorizados de Firebase y las credenciales administradas. No publiques los archivos `.env`, claves de servicio ni copias de seguridad de la base.
