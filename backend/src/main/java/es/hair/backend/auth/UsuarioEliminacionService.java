package es.hair.backend.auth;

import es.hair.backend.auth.dto.SolicitudEliminacionResponse;
import es.hair.backend.citas.CitasException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
public class UsuarioEliminacionService {

    private final UsuarioDao usuarioDao;
    private final ReservaCorreoDao reservaCorreoDao;
    private final UsuarioEliminacionDao eliminacionDao;

    public UsuarioEliminacionService(
            UsuarioDao usuarioDao,
            ReservaCorreoDao reservaCorreoDao,
            UsuarioEliminacionDao eliminacionDao) {
        this.usuarioDao = Objects.requireNonNull(usuarioDao);
        this.reservaCorreoDao = Objects.requireNonNull(reservaCorreoDao);
        this.eliminacionDao = Objects.requireNonNull(eliminacionDao);
    }

    @Transactional
    public SolicitudEliminacionResponse solicitar(Long usuarioId) {
        Objects.requireNonNull(usuarioId, "El usuario autenticado es obligatorio");
        Usuario preliminar = usuarioDao.buscarPorId(usuarioId)
                .orElseThrow(() -> new CitasException(
                        HttpStatus.NOT_FOUND, "No se encontró la cuenta."));
        var reservaActiva = reservaCorreoDao.buscarReservaActiva(
                usuarioId, preliminar.email());
        Usuario actual = usuarioDao.buscarPorIdParaActualizar(usuarioId)
                .orElseThrow(() -> new CitasException(
                        HttpStatus.NOT_FOUND, "No se encontró la cuenta."));

        if (!preliminar.firebaseUid().equals(actual.firebaseUid())
                || !preliminar.email().equals(actual.email())) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "La identidad cambió durante la operación. Vuelve a intentarlo.");
        }
        if (actual.estado() != EstadoUsuario.ACTIVO && actual.estado() != EstadoUsuario.PENDIENTE) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "Solo se pueden eliminar cuentas activas o pendientes de verificación.");
        }

        reservaActiva.ifPresent(reserva -> reservaCorreoDao.liberar(reserva.id()));
        usuarioDao.actualizarEstadoPorId(usuarioId, EstadoUsuario.INACTIVO);
        Long solicitudId = eliminacionDao.crearSolicitud(usuarioId, actual.firebaseUid());
        return new SolicitudEliminacionResponse(solicitudId, "PENDIENTE");
    }
}
