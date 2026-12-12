# Protocolo productivo de citas y bloqueos de agenda

**Estado:** implementado en JDBC/MySQL InnoDB.
**Fuente de coordinación:** `agenda_dia_lock`.
**Transacción:** las operaciones modificadoras se ejecutan mediante los proxies transaccionales de Spring y comparten el `DataSource` de la aplicación.

## Orden de adquisición

1. Calcular todas las fechas afectadas.
2. Crear idempotentemente una fila `agenda_dia_lock` por fecha y bloquearlas en orden ascendente mediante `SELECT ... FOR UPDATE`.
3. Bloquear las filas de usuario en orden numérico ascendente cuando haya más de un usuario afectado.
4. Leer/bloquear las citas afectadas y revalidar bajo esos bloqueos.
5. Escribir la reserva, cancelación o bloqueo administrativo.

No se usan `GET_LOCK` ni locks de sesión MySQL. La fila de agenda es persistente y el bloqueo de InnoDB se libera al commit o rollback.

## Flujos cubiertos

- La reserva de cliente, la reserva administrativa y el flujo alternativo usan el bloqueo de fecha antes del usuario y validan de nuevo la disponibilidad antes de insertar.
- Las cancelaciones de cliente y administrador leen inicialmente la fecha, adquieren los bloqueos de fecha y usuario, vuelven a leer la cita para actualizarla y detectan si cambió de fecha.
- `cancelarPorBloqueo` requiere una transacción existente (`Propagation.MANDATORY`), bloquea fechas, usuarios y citas, y verifica que el conjunto leído coincide con las filas canceladas.
- Los bloqueos de día y horario adquieren el mismo bloqueo de fecha que las reservas. La creación del cierre y la cancelación de citas solapadas se confirman o revierten conjuntamente.
- Las fechas y usuarios múltiples se ordenan antes de bloquearlos para reducir ciclos de espera.

## Límites conocidos

- No hay reintento automático acotado ante deadlocks. InnoDB/Spring revierte la transacción y propaga el error; reintentar requiere iniciar una transacción nueva.
- El cambio de fecha de una cita durante una cancelación produce conflicto y rollback. No existe actualmente una operación productiva de reprogramación con reinicio automático bajo la fecha nueva.
- Hay pruebas MySQL para reservas/cancelaciones concurrentes y rollback; falta la prueba de integración de carrera entre reserva y cierre administrativo.
- La coordinación depende de que todos los escritores de citas y bloqueos utilicen este protocolo. SQL externo o un futuro flujo que lo omita no queda coordinado por `agenda_dia_lock`.

## API administrativa de agenda

Las rutas están bajo `/api/admin` y requieren `ROLE_ADMIN`. Crear o retirar cierres diarios y horarios se ejecuta en una transacción. Al crear un cierre, se cancelan las citas confirmadas que se solapan y se devuelve el número cancelado. El intervalo horario es semiabierto para la detección de solapamiento: una cita que termina exactamente al inicio del cierre no se considera solapada.

Ver [endpoints](./endpoints.md) para las rutas y cuerpos HTTP.
