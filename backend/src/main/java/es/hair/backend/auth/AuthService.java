package es.hair.backend.auth;

import es.hair.backend.auth.dto.UsuarioDto;
import es.hair.backend.auth.dto.ActualizarPerfilRequest;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.auth.exception.ReservaCorreoExpiradaException;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.auth.exception.UsuarioInactivoException;
import es.hair.backend.auth.security.UsuarioAutenticado;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class AuthService {

    private static final String DEFAULT_NAME = "Usuario";
    private static final String DEFAULT_SURNAME = "Sin especificar";
    private static final int RESERVATION_VALIDITY_DAYS = 7;

    private final UsuarioDao usuarios;
    private final ReservaCorreoDao reservasCorreo;
    private final String adminFirebaseUid;
    private final Clock clock;

    public AuthService(UsuarioDao usuarios, ReservaCorreoDao reservasCorreo,
                       @Value("${app.admin.firebase-uid:}") String adminFirebaseUid, Clock clock) {
        this.usuarios = usuarios;
        this.reservasCorreo = reservasCorreo;
        this.adminFirebaseUid = adminFirebaseUid;
        this.clock = clock;
    }

    @Transactional
    public UsuarioAutenticado autenticar(FirebaseIdentity identity) {
        String email = identity.email();
        EstadoUsuario estadoObjetivo = identity.emailVerified() ? EstadoUsuario.ACTIVO : EstadoUsuario.PENDIENTE;
        Usuario usuario = usuarios.buscarPorFirebaseUid(identity.uid()).orElse(null);
        boolean usuarioNuevo = false;
        boolean correoCambiado = false;
 
        if (usuario == null) {
            if (usuarios.buscarPorEmail(email).isPresent()) {
                throw new UsuarioDuplicadoException();
            }
            String[] nombre = separarNombre(identity.displayName());
            try {
                usuario = usuarios.crearDesdeFirebase(
                        identity.uid(), nombre[0], nombre[1], email, estadoObjetivo);
                usuarioNuevo = true;
            } catch (UsuarioDuplicadoException e) {
                usuario = usuarios.buscarPorFirebaseUid(identity.uid()).orElseThrow(() -> e);
            }
        }

        if (usuario.estado() == EstadoUsuario.INACTIVO) {
            throw new UsuarioInactivoException();
        }

        boolean emailCambiado = !usuario.email().equals(email);
        if (emailCambiado && usuarios.buscarPorEmail(email)
                .filter(otro -> !otro.firebaseUid().equals(identity.uid())).isPresent()) {
            throw new UsuarioDuplicadoException();
        }
        if (emailCambiado) {
            liberarReservaActual(usuario.id(), usuario.email());
            usuario = usuarios.actualizarIdentidad(identity.uid(), email, estadoObjetivo);
            correoCambiado = true;
        } else if (usuario.estado() != estadoObjetivo) {
            usuario = usuarios.actualizarEstado(identity.uid(), estadoObjetivo);
        }
        sincronizarReservaCorreo(usuario, identity, usuarioNuevo || correoCambiado);
        return new UsuarioAutenticado(
                usuario.id(), usuario.email(), rolEfectivo(identity.uid(), usuario.rol()), usuario.estado());
    }

    private void sincronizarReservaCorreo(
            Usuario usuario, FirebaseIdentity identity, boolean necesitaHistorial) {
        Optional<ReservaCorreoDao.ReservaCorreo> reservaActiva =
                reservasCorreo.buscarReservaActiva(usuario.id(), identity.email());

        if (identity.emailVerified()) {
            if (necesitaHistorial && reservaActiva.isEmpty()) {
                ReservaCorreoDao.ReservaCorreo nueva = crearReservaCorreo(usuario, identity);
                reservasCorreo.liberar(nueva.id());
            } else {
                reservaActiva.ifPresent(reserva -> reservasCorreo.liberar(reserva.id()));
            }
            return;
        }

        if (reservaActiva.isEmpty()) {
            reservaActiva = Optional.of(crearReservaCorreo(usuario, identity));
        }
        ReservaCorreoDao.ReservaCorreo reserva = reservaActiva.orElseThrow();
        if (reserva.estado() == EstadoReservaCorreo.ERROR) {
            if (!reservasCorreo.reintentar(reserva.id(), LocalDateTime.now(clock))) {
                throw new ReservaCorreoExpiradaException();
            }
        }
    }

    private ReservaCorreoDao.ReservaCorreo crearReservaCorreo(Usuario usuario, FirebaseIdentity identity) {
        String claveIdempotencia = UUID.randomUUID().toString();
        LocalDateTime expiraEn = LocalDateTime.now(clock).plusDays(RESERVATION_VALIDITY_DAYS).withNano(0);
        long reservaId = reservasCorreo.reservar(
                identity.email(), identity.uid(), usuario.id(), claveIdempotencia, expiraEn);
        return reservasCorreo.buscarPorUsuarioYClave(usuario.id(), claveIdempotencia)
                .filter(reserva -> reserva.id() == reservaId)
                .orElseThrow(() -> new RepositorioException(
                        "No se encontró la reserva de correo recién creada"));
    }

    private void liberarReservaActual(long usuarioId, String emailActual) {
        reservasCorreo.buscarReservaActiva(usuarioId, emailActual)
                .ifPresent(reserva -> reservasCorreo.liberar(reserva.id()));
    }

    public UsuarioDto usuarioActual(UsuarioAutenticado autenticado) {
        Usuario usuario = usuarios.buscarPorId(autenticado.id())
                .filter(Usuario::activo)
                .orElseThrow(UsuarioInactivoException::new);
        return new UsuarioDto(
                usuario.id(),
                usuario.nombre(),
                usuario.apellidos(),
                usuario.email(),
                usuario.telefono(),
                autenticado.rol());
    }

    @Transactional
    public UsuarioDto actualizarPerfil(UsuarioAutenticado autenticado, ActualizarPerfilRequest solicitud) {
        Objects.requireNonNull(autenticado, "El usuario autenticado es obligatorio");
        Objects.requireNonNull(solicitud, "Los datos del perfil son obligatorios");
        Usuario usuario = usuarios.actualizarPerfil(
                autenticado.id(),
                solicitud.nombre(),
                solicitud.apellidos(),
                solicitud.telefono());
        return UsuarioDto.desde(new Usuario(
                usuario.id(),
                usuario.firebaseUid(),
                usuario.nombre(),
                usuario.apellidos(),
                usuario.email(),
                usuario.telefono(),
                rolEfectivo(usuario.firebaseUid(), usuario.rol()),
                usuario.estado(),
                usuario.createdAt()));
    }

    private Rol rolEfectivo(String firebaseUid, Rol rolPersistido) {
        return rolPersistido == Rol.ADMIN
                || (!adminFirebaseUid.isBlank() && adminFirebaseUid.equals(firebaseUid))
                ? Rol.ADMIN
                : Rol.CLIENTE;
    }

    private String[] separarNombre(String displayName) {
        String nombreCompleto = displayName == null ? "" : displayName.trim();
        if (nombreCompleto.isBlank()) {
            return new String[]{DEFAULT_NAME, DEFAULT_SURNAME};
        }
        int separador = nombreCompleto.indexOf(' ');
        if (separador < 0) {
            return new String[]{nombreCompleto, DEFAULT_SURNAME};
        }
        String nombre = nombreCompleto.substring(0, separador).trim();
        String apellidos = nombreCompleto.substring(separador + 1).trim();
        return new String[]{
                nombre.isBlank() ? DEFAULT_NAME : nombre,
                apellidos.isBlank() ? DEFAULT_SURNAME : apellidos
        };
    }

}
