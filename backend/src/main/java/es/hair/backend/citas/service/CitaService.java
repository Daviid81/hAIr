package es.hair.backend.citas.service;

import es.hair.backend.citas.dao.AgendaDiaLockDao;
import es.hair.backend.citas.event.CitaCanceladaEvent;
import es.hair.backend.citas.config.HorarioProperties;
import es.hair.backend.citas.dao.CitaDao;
import es.hair.backend.citas.dto.CitaAdminResponse;
import es.hair.backend.citas.dto.CitaResponse;
import es.hair.backend.citas.dto.CrearCitaAdminRequest;
import es.hair.backend.citas.dto.CrearCitaRequest;
import es.hair.backend.citas.exception.CancelacionBloqueoInconsistenteException;
import es.hair.backend.citas.exception.CitaAjenaException;
import es.hair.backend.citas.exception.CitaEnPasadoException;
import es.hair.backend.citas.exception.CitaFuturaExistenteException;
import es.hair.backend.citas.exception.CitaNoCancelableException;
import es.hair.backend.citas.exception.CitaNoEncontradaException;
import es.hair.backend.citas.exception.DependenciaCitasNoConfiguradaException;
import es.hair.backend.citas.exception.HuecoNoDisponibleException;
import es.hair.backend.citas.exception.UsuarioDestinoNoValidoException;
import es.hair.backend.citas.integration.DisponibilidadConsulta;
import es.hair.backend.citas.integration.UsuarioConsulta;
import es.hair.backend.citas.integration.UsuarioConsulta.DatosClienteCita;
import es.hair.backend.citas.model.Cita;
import es.hair.backend.citas.model.EstadoCita;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class CitaService {

    private static final int DURACION_CITA_MINUTOS = 40;
    private static final LocalTime FIN_PLAZO_CANCELACION = LocalTime.of(23, 59, 59, 999_999_999);

    private final CitaDao citaDao;
    private final AgendaDiaLockDao agendaDiaLockDao;
    private final HorarioProperties horario;
    private final ObjectProvider<DisponibilidadConsulta> disponibilidadProvider;
    private final ObjectProvider<UsuarioConsulta> usuarioProvider;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public CitaService(
            CitaDao citaDao,
            AgendaDiaLockDao agendaDiaLockDao,
            HorarioProperties horario,
            ObjectProvider<DisponibilidadConsulta> disponibilidadProvider,
            ObjectProvider<UsuarioConsulta> usuarioProvider,
            ApplicationEventPublisher eventPublisher
    ) {
        this(citaDao, agendaDiaLockDao, horario, disponibilidadProvider, usuarioProvider,
                Clock.system(horario.getZonaHoraria()), eventPublisher);
    }

    CitaService(
            CitaDao citaDao,
            AgendaDiaLockDao agendaDiaLockDao,
            HorarioProperties horario,
            ObjectProvider<DisponibilidadConsulta> disponibilidadProvider,
            ObjectProvider<UsuarioConsulta> usuarioProvider,
            Clock clock,
            ApplicationEventPublisher eventPublisher
    ) {
        this.citaDao = Objects.requireNonNull(citaDao);
        this.agendaDiaLockDao = Objects.requireNonNull(agendaDiaLockDao);
        this.horario = Objects.requireNonNull(horario);
        this.disponibilidadProvider = Objects.requireNonNull(disponibilidadProvider);
        this.usuarioProvider = Objects.requireNonNull(usuarioProvider);
        this.clock = Objects.requireNonNull(clock);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
    }

    @Transactional
    public CitaResponse crearParaCliente(Long usuarioAutenticadoId, CrearCitaRequest solicitud) {
        Objects.requireNonNull(usuarioAutenticadoId, "El usuario autenticado es obligatorio");
        Objects.requireNonNull(solicitud, "La solicitud de cita es obligatoria");

        LocalDateTime ahora = ahoraLocal();
        LocalDateTime inicio = combinar(solicitud.fecha(), solicitud.horaInicio());
        agendaDiaLockDao.bloquearFechas(List.of(inicio.toLocalDate()));
        bloquearUsuario(usuarioAutenticadoId);
        validarInicioFuturo(inicio, ahora);
        validarHuecoDisponible(inicio);
        validarSinOtraCitaFutura(usuarioAutenticadoId, ahora, null);

        return crearCita(usuarioAutenticadoId, inicio);
    }

    @Transactional
    public CitaAdminResponse crearParaAdministrador(CrearCitaAdminRequest solicitud) {
        Objects.requireNonNull(solicitud, "La solicitud administrativa es obligatoria");

        LocalDateTime inicio = combinar(solicitud.fecha(), solicitud.horaInicio());
        agendaDiaLockDao.bloquearFechas(List.of(inicio.toLocalDate()));
        bloquearUsuario(solicitud.usuarioId());
        UsuarioConsulta usuarios = usuarios();
        UsuarioConsulta.UsuarioActivoParaCita usuario = usuarios
                .obtenerUsuarioActivoParaCita(solicitud.usuarioId())
                .orElseThrow(() -> new UsuarioDestinoNoValidoException(solicitud.usuarioId()));

        LocalDateTime ahora = ahoraLocal();
        validarInicioFuturo(inicio, ahora);
        validarHuecoDisponible(inicio);
        validarSinOtraCitaFutura(usuario.id(), ahora, null);

        CitaResponse cita = crearCita(usuario.id(), inicio);
        return enriquecerParaAdministrador(cita, usuario.id());
    }

    @Transactional(readOnly = true)
    public List<CitaResponse> obtenerMias(Long usuarioAutenticadoId) {
        Objects.requireNonNull(usuarioAutenticadoId, "El usuario autenticado es obligatorio");
        LocalDateTime ahora = ahoraLocal();
        return citaDao.buscarPorUsuario(usuarioAutenticadoId).stream()
                .map(cita -> convertir(cita, ahora))
                .toList();
    }

    @Transactional(readOnly = true)
    public CitaResponse obtenerPorIdParaCliente(Long usuarioAutenticadoId, Long citaId) {
        Objects.requireNonNull(usuarioAutenticadoId, "El usuario autenticado es obligatorio");
        Cita cita = buscarObligatoria(citaId);
        comprobarPropiedad(cita, usuarioAutenticadoId);
        return convertir(cita, ahoraLocal());
    }

    @Transactional(readOnly = true)
    public List<CitaAdminResponse> consultarPorFecha(LocalDate fecha, EstadoCita estado) {
        Objects.requireNonNull(fecha, "La fecha es obligatoria");
        List<Cita> citas = citaDao.buscarPorFechaYEstado(fecha, estado);
        Map<Long, DatosClienteCita> clientes = cargarClientes(citas);
        LocalDateTime ahora = ahoraLocal();

        return citas.stream()
                .map(cita -> convertirParaAdministrador(cita, clientes, ahora))
                .toList();
    }

    @Transactional
    public CitaResponse cancelarPorCliente(Long usuarioAutenticadoId, Long citaId) {
        Objects.requireNonNull(usuarioAutenticadoId, "El usuario autenticado es obligatorio");
        Cita preliminar = buscarObligatoria(citaId);
        agendaDiaLockDao.bloquearFechas(List.of(preliminar.inicio().toLocalDate()));
        bloquearUsuario(usuarioAutenticadoId);
        Cita cita = buscarParaActualizar(citaId);
        comprobarMismaFecha(preliminar, cita);
        comprobarPropiedad(cita, usuarioAutenticadoId);
        comprobarConfirmada(cita);

        LocalDateTime ahora = ahoraLocal();
        LocalDateTime limite = calcularLimiteCancelacion(cita.inicio().toLocalDate());
        if (ahora.isAfter(limite)) {
            throw new CitaNoCancelableException(
                    "El plazo de cancelación para esta cita ha finalizado");
        }

        if (!citaDao.cancelarConfirmadaPorId(citaId)) {
            throw new CitaNoCancelableException(
                    "La cita ya no está confirmada o fue modificada");
        }
        return convertir(citaConEstado(cita, EstadoCita.CANCELADA), ahoraLocal());
    }

    @Transactional
    public CitaAdminResponse cancelarPorAdministrador(Long citaId) {
        Cita preliminar = buscarObligatoria(citaId);
        agendaDiaLockDao.bloquearFechas(List.of(preliminar.inicio().toLocalDate()));
        bloquearUsuario(preliminar.usuarioId());
        Cita cita = buscarParaActualizar(citaId);
        comprobarMismaFecha(preliminar, cita);
        comprobarConfirmada(cita);
        if (!citaDao.cancelarConfirmadaPorId(citaId)) {
            throw new CitaNoCancelableException(
                    "La cita ya no está confirmada o fue modificada");
        }
        eventPublisher.publishEvent(new CitaCanceladaEvent(
                cita.id(), cita.usuarioId(), cita.inicio(), "por un ajuste de agenda de la barbería"));
        CitaResponse respuesta = convertir(citaConEstado(cita, EstadoCita.CANCELADA), ahoraLocal());
        return enriquecerParaAdministrador(respuesta, cita.usuarioId());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<CitaAdminCancelacion> cancelarPorBloqueo(LocalDateTime inicio, LocalDateTime fin) {
        return cancelarPorBloqueo(inicio, fin, "por un cierre de agenda");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public List<CitaAdminCancelacion> cancelarPorBloqueo(
            LocalDateTime inicio, LocalDateTime fin, String motivo) {
        validarIntervalo(inicio, fin);
        agendaDiaLockDao.bloquearFechas(fechasAfectadas(inicio, fin));
        List<Cita> preliminares = citaDao.buscarSolapamientosConfirmados(inicio, fin);
        preliminares.stream()
                .map(Cita::usuarioId)
                .distinct()
                .sorted()
                .forEach(this::bloquearUsuario);
        List<Cita> afectadas =
                citaDao.buscarSolapamientosConfirmadosParaActualizar(inicio, fin);
        if (!mismasCitas(preliminares, afectadas)) {
            throw new CancelacionBloqueoInconsistenteException(
                    preliminares.size(), afectadas.size());
        }
        int actualizadas = citaDao.cancelarConfirmadasSolapadasEnIntervalo(inicio, fin);

        if (actualizadas != afectadas.size()) {
            throw new CancelacionBloqueoInconsistenteException(afectadas.size(), actualizadas);
        }

        Map<Long, DatosClienteCita> clientes = cargarClientes(afectadas);
        List<CitaAdminCancelacion> cancelaciones = afectadas.stream()
                .map(cita -> {
                    DatosClienteCita cliente = clientes.get(cita.usuarioId());
                    if (cliente == null) {
                        throw new UsuarioDestinoNoValidoException(cita.usuarioId());
                    }
                    return new CitaAdminCancelacion(
                            cita.id(),
                            cita.usuarioId(),
                            cliente.nombre(),
                            cliente.apellidos(),
                            cita.inicio(),
                            cita.fin());
                })
                .toList();
        cancelaciones.forEach(cancelacion -> eventPublisher.publishEvent(new CitaCanceladaEvent(
                cancelacion.citaId(),
                cancelacion.usuarioId(),
                cancelacion.inicio(),
                motivo)));
        return cancelaciones;
    }

    private CitaResponse crearCita(Long usuarioId, LocalDateTime inicio) {
        LocalDateTime fin = inicio.plusMinutes(DURACION_CITA_MINUTOS);
        Long citaId = citaDao.insertar(new Cita(
                null,
                usuarioId,
                inicio,
                fin,
                EstadoCita.CONFIRMADA,
                null,
                null
        ));
        return convertir(new Cita(
                citaId,
                usuarioId,
                inicio,
                fin,
                EstadoCita.CONFIRMADA,
                null,
                null
        ), ahoraLocal());
    }

    private CitaAdminResponse enriquecerParaAdministrador(CitaResponse respuesta, Long usuarioId) {
        Map<Long, DatosClienteCita> clientes = cargarClientesPorIds(Set.of(usuarioId));
        DatosClienteCita cliente = clientes.get(usuarioId);
        if (cliente == null) {
            throw new UsuarioDestinoNoValidoException(usuarioId);
        }
        return new CitaAdminResponse(
                respuesta.id(),
                usuarioId,
                cliente.nombre(),
                cliente.apellidos(),
                cliente.telefono(),
                respuesta.inicio(),
                respuesta.fin(),
                respuesta.estado()
        );
    }

    private CitaAdminResponse convertirParaAdministrador(
            Cita cita,
            Map<Long, DatosClienteCita> clientes,
            LocalDateTime ahora
    ) {
        DatosClienteCita cliente = clientes.get(cita.usuarioId());
        if (cliente == null) {
            throw new UsuarioDestinoNoValidoException(cita.usuarioId());
        }
        CitaResponse respuesta = convertir(cita, ahora);
        return new CitaAdminResponse(
                respuesta.id(),
                cita.usuarioId(),
                cliente.nombre(),
                cliente.apellidos(),
                cliente.telefono(),
                respuesta.inicio(),
                respuesta.fin(),
                respuesta.estado()
        );
    }

    private Map<Long, DatosClienteCita> cargarClientes(List<Cita> citas) {
        Set<Long> usuarioIds = citas.stream()
                .map(Cita::usuarioId)
                .collect(Collectors.toUnmodifiableSet());
        return cargarClientesPorIds(usuarioIds);
    }

    private Map<Long, DatosClienteCita> cargarClientesPorIds(Set<Long> usuarioIds) {
        if (usuarioIds.isEmpty()) {
            return Map.of();
        }
        return Map.copyOf(usuarios().obtenerDatosClientesPorIds(usuarioIds));
    }

    private Cita buscarObligatoria(Long citaId) {
        return citaDao.buscarPorId(citaId).orElseThrow(
                () -> new CitaNoEncontradaException(citaId));
    }

    private Cita buscarParaActualizar(Long citaId) {
        return citaDao.buscarPorIdParaActualizar(citaId).orElseThrow(
                () -> new CitaNoEncontradaException(citaId));
    }

    private void bloquearUsuario(Long usuarioId) {
        if (!citaDao.bloquearUsuario(usuarioId)) {
            throw new UsuarioDestinoNoValidoException(usuarioId);
        }
    }

    private void comprobarMismaFecha(Cita preliminar, Cita actual) {
        if (!preliminar.inicio().toLocalDate().equals(actual.inicio().toLocalDate())) {
            throw new CitaNoCancelableException(
                    "La fecha de la cita cambió durante la operación. Vuelve a intentarlo");
        }
    }

    private List<LocalDate> fechasAfectadas(LocalDateTime inicio, LocalDateTime fin) {
        LocalDate ultimaFecha = fin.minusNanos(1).toLocalDate();
        List<LocalDate> fechas = new java.util.ArrayList<>();
        for (LocalDate fecha = inicio.toLocalDate();
             !fecha.isAfter(ultimaFecha);
             fecha = fecha.plusDays(1)) {
            fechas.add(fecha);
        }
        return List.copyOf(fechas);
    }

    private boolean mismasCitas(List<Cita> preliminares, List<Cita> actuales) {
        if (preliminares.size() != actuales.size()) {
            return false;
        }
        Map<Long, Cita> porId = preliminares.stream()
                .collect(Collectors.toMap(Cita::id, cita -> cita));
        return actuales.stream().allMatch(actual -> {
            Cita preliminar = porId.get(actual.id());
            return preliminar != null
                    && preliminar.usuarioId().equals(actual.usuarioId())
                    && preliminar.inicio().equals(actual.inicio());
        });
    }

    private Cita citaConEstado(Cita cita, EstadoCita estado) {
        return new Cita(
                cita.id(),
                cita.usuarioId(),
                cita.inicio(),
                cita.fin(),
                estado,
                cita.createdAt(),
                cita.updatedAt()
        );
    }

    private void validarSinOtraCitaFutura(Long usuarioId, LocalDateTime ahora,
                                           Long excluirCitaId) {
        Optional<Cita> existente =
                citaDao.buscarCitaFuturaConfirmada(usuarioId, ahora, excluirCitaId);
        if (existente.isPresent()) {
            Cita cita = existente.orElseThrow();
            throw new CitaFuturaExistenteException(cita.id(), convertir(cita, ahora).inicio());
        }
    }

    private void validarHuecoDisponible(LocalDateTime inicio) {
        if (!disponibilidad().estaDisponible(inicio)) {
            throw new HuecoNoDisponibleException(inicio);
        }
    }

    private void validarInicioFuturo(LocalDateTime inicio, LocalDateTime ahora) {
        if (!inicio.isAfter(ahora)) {
            throw new CitaEnPasadoException(inicio);
        }
    }

    private void comprobarPropiedad(Cita cita, Long usuarioAutenticadoId) {
        if (!cita.usuarioId().equals(usuarioAutenticadoId)) {
            throw new CitaAjenaException();
        }
    }

    private void comprobarConfirmada(Cita cita) {
        if (cita.estado() != EstadoCita.CONFIRMADA) {
            throw new CitaNoCancelableException("La cita no está confirmada");
        }
    }

    private CitaResponse convertir(Cita cita, LocalDateTime ahora) {
        ZoneId zoneId = horario.getZonaHoraria();
        LocalDateTime limiteLocal = calcularLimiteCancelacion(cita.inicio().toLocalDate());
        return new CitaResponse(
                cita.id(),
                cita.inicio().atZone(zoneId).toOffsetDateTime(),
                cita.fin().atZone(zoneId).toOffsetDateTime(),
                cita.estado(),
                cita.estado() == EstadoCita.CONFIRMADA && !ahora.isAfter(limiteLocal),
                limiteLocal.atZone(zoneId).toOffsetDateTime()
        );
    }

    private LocalDateTime calcularLimiteCancelacion(LocalDate fechaCita) {
        return fechaCita.minusDays(2).atTime(FIN_PLAZO_CANCELACION);
    }

    private LocalDateTime combinar(LocalDate fecha, LocalTime hora) {
        Objects.requireNonNull(fecha, "La fecha es obligatoria");
        Objects.requireNonNull(hora, "La hora de inicio es obligatoria");
        return LocalDateTime.of(fecha, hora);
    }

    private LocalDateTime ahoraLocal() {
        return LocalDateTime.now(clock);
    }

    private void validarIntervalo(LocalDateTime inicio, LocalDateTime fin) {
        Objects.requireNonNull(inicio, "El inicio del intervalo es obligatorio");
        Objects.requireNonNull(fin, "El fin del intervalo es obligatorio");
        if (!inicio.isBefore(fin)) {
            throw new IllegalArgumentException("El intervalo debe cumplir inicio < fin");
        }
    }

    private DisponibilidadConsulta disponibilidad() {
        return Optional.ofNullable(disponibilidadProvider.getIfAvailable())
                .orElseThrow(() -> new DependenciaCitasNoConfiguradaException(
                        DisponibilidadConsulta.class.getSimpleName()));
    }

    private UsuarioConsulta usuarios() {
        return Optional.ofNullable(usuarioProvider.getIfAvailable())
                .orElseThrow(() -> new DependenciaCitasNoConfiguradaException(
                        UsuarioConsulta.class.getSimpleName()));
    }

    public record CitaAdminCancelacion(
            Long citaId,
            Long usuarioId,
            String nombre,
            String apellidos,
            LocalDateTime inicio,
            LocalDateTime fin
    ) {
    }
}
