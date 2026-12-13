package es.hair.backend.auth;

import es.hair.backend.auth.dto.UsuarioAdminResponse;
import es.hair.backend.auth.dto.PaginaUsuariosAdminResponse;
import es.hair.backend.citas.CitasException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class UsuarioAdministracionService {

    private static final int TAMANO_PAGINA_MAXIMO = 100;

    private final UsuarioDao usuarioDao;
    private final ReservaCorreoDao reservaCorreoDao;
    private final UsuarioEliminacionDao eliminacionDao;

    public UsuarioAdministracionService(
            UsuarioDao usuarioDao,
            ReservaCorreoDao reservaCorreoDao,
            UsuarioEliminacionDao eliminacionDao) {
        this.usuarioDao = Objects.requireNonNull(usuarioDao);
        this.reservaCorreoDao = Objects.requireNonNull(reservaCorreoDao);
        this.eliminacionDao = Objects.requireNonNull(eliminacionDao);
    }

    @Transactional(readOnly = true)
    public PaginaUsuariosAdminResponse listarClientes(
            int pagina, int tamano, String busqueda, EstadoUsuario estado) {
        if (pagina < 0) {
            throw new CitasException(HttpStatus.BAD_REQUEST, "La página no puede ser negativa.");
        }
        if (tamano < 1 || tamano > TAMANO_PAGINA_MAXIMO) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "El tamaño de página debe estar entre 1 y " + TAMANO_PAGINA_MAXIMO + ".");
        }

        String criterio = busqueda == null ? "" : busqueda.strip().toLowerCase(Locale.ROOT);
        if (criterio.length() > 100) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "La búsqueda no puede superar los 100 caracteres.");
        }

        try {
            Math.multiplyExact(pagina, tamano);
        } catch (ArithmeticException e) {
            throw new CitasException(HttpStatus.BAD_REQUEST, "La página solicitada está fuera de rango.");
        }

        long total = usuarioDao.contarClientesParaAdministracion(criterio, estado);
        long paginas = total == 0 ? 0 : (total - 1) / tamano + 1;
        int paginaEfectiva = paginas == 0
                ? 0
                : Math.toIntExact(Math.min((long) pagina, paginas - 1));
        int offsetEfectivo = Math.multiplyExact(paginaEfectiva, tamano);
        List<UsuarioAdminResponse> contenido = total == 0
                ? List.of()
                : usuarioDao.buscarClientesParaAdministracion(
                        criterio, estado, tamano, offsetEfectivo).stream()
                .map(UsuarioAdminResponse::desde)
                .toList();
        return new PaginaUsuariosAdminResponse(contenido, paginaEfectiva, tamano, total, paginas);
    }

    @Transactional(readOnly = true)
    public UsuarioAdminResponse consultarCliente(Long usuarioId) {
        Usuario cliente = usuarioDao.buscarPorId(Objects.requireNonNull(usuarioId))
                .filter(usuario -> usuario.rol() == Rol.CLIENTE)
                .orElseThrow(() -> new CitasException(
                        HttpStatus.NOT_FOUND, "No se encontró el cliente."));
        return UsuarioAdminResponse.desde(cliente);
    }

    @Transactional
    public UsuarioAdminResponse desactivar(Long usuarioId, Long administradorId) {
        Objects.requireNonNull(usuarioId, "El usuario objetivo es obligatorio");
        Objects.requireNonNull(administradorId, "El administrador autenticado es obligatorio");
        if (usuarioId.equals(administradorId)) {
            throw new CitasException(HttpStatus.BAD_REQUEST,
                    "Un administrador no puede desactivar su propia cuenta.");
        }

        Usuario preliminar = usuarioDao.buscarPorId(usuarioId)
                .orElseThrow(() -> new CitasException(
                        HttpStatus.NOT_FOUND, "No se encontró el usuario."));
        var reservaActiva = reservaCorreoDao.buscarReservaActiva(
                usuarioId, preliminar.email());
        Usuario actual = bloquearUsuario(usuarioId);
        comprobarIdentidadSinCambios(preliminar, actual);
        reservaActiva.ifPresent(reserva -> reservaCorreoDao.liberar(reserva.id()));

        Usuario inactivo = usuarioDao.actualizarEstadoPorId(usuarioId, EstadoUsuario.INACTIVO);
        return UsuarioAdminResponse.desde(inactivo);
    }

    @Transactional
    public UsuarioAdminResponse reactivar(Long usuarioId) {
        Objects.requireNonNull(usuarioId, "El usuario objetivo es obligatorio");
        Usuario actual = bloquearUsuario(usuarioId);
        if (eliminacionDao.existeSolicitud(usuarioId)) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "No se puede reactivar una cuenta cuya eliminación ya se solicitó.");
        }
        if (actual.estado() != EstadoUsuario.INACTIVO) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "Solo se pueden reactivar cuentas INACTIVO.");
        }

        Usuario pendiente = usuarioDao.actualizarEstadoPorId(usuarioId, EstadoUsuario.PENDIENTE);
        return UsuarioAdminResponse.desde(pendiente);
    }

    private Usuario bloquearUsuario(Long usuarioId) {
        return usuarioDao.buscarPorIdParaActualizar(usuarioId)
                .orElseThrow(() -> new CitasException(
                        HttpStatus.NOT_FOUND, "No se encontró el usuario."));
    }

    private void comprobarIdentidadSinCambios(Usuario preliminar, Usuario actual) {
        if (!preliminar.firebaseUid().equals(actual.firebaseUid())
                || !preliminar.email().equals(actual.email())) {
            throw new CitasException(HttpStatus.CONFLICT,
                    "La identidad del usuario cambió durante la operación. Vuelve a intentarlo.");
        }
    }
}
