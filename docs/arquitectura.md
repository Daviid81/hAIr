## Organización del backend

El backend Java se estructura por funcionalidad y, dentro de cada área, por responsabilidad:

- `admin/controller`, `auth/controller`, `ai/controller` y `citas/controller` contienen los adaptadores HTTP de cada área; los componentes transversales están en `common/controller`.
- `citas/dao` concentra el acceso SQL de agenda y citas; `citas/service` contiene los servicios de gestión administrativa y el flujo alternativo de citas.
- `citas/event` y `citas/notification` separan los eventos de dominio de sus notificaciones por correo.
- `auth`, `ai` y `common` mantienen sus servicios, modelos y adaptadores propios.

El flujo principal de reservas (`CitasService` y `CitasDao`) sigue en el paquete raíz de `citas`, separado del flujo alternativo (`citas/service/CitaService` y `citas/dao/CitaDao`). Se conservan ambos flujos para evitar cambios de comportamiento mientras se define su unificación.