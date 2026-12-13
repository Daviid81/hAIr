package es.hair.backend.citas;

import com.zaxxer.hikari.HikariDataSource;
import es.hair.backend.auth.Usuario;
import es.hair.backend.auth.UsuarioDao;
import es.hair.backend.citas.CitasDtos.CitaResponse;
import es.hair.backend.citas.CitasDtos.ReservaRequest;
import es.hair.backend.citas.dto.CrearCitaRequest;
import es.hair.backend.citas.integration.DisponibilidadConsulta;
import es.hair.backend.citas.integration.UsuarioConsulta;
import es.hair.backend.citas.integration.UsuarioConsulta.DatosClienteCita;
import es.hair.backend.citas.integration.UsuarioConsulta.UsuarioActivoParaCita;
import es.hair.backend.citas.service.CitaService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.context.annotation.Primary;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pruebas de concurrencia del flujo principal de citas (CitasService/CitasDao) contra MySQL real.
 *
 * <p>
 * <strong>Base de datos:</strong> solo se ejecuta si la base activa se llama exactamente
 * {@value #BASE_EXCLUSIVA}. Cualquier otro nombre, incluido {@code hAIr} y cualquier base
 * terminada en {@code _test} distinta de esa, hace que la clase se omita (assumption) y no
 * se ejecute ningún test ni ninguna escritura.</p>
 *
 * <p>
 * <strong>Transacciones:</strong> cada participante concurrente invoca el bean real
 * {@code CitasService} desde un hilo distinto. La clase de test no es transaccional, así que
 * las operaciones atraviesan el proxy de Spring y gestionan sus propias transacciones.</p>
 *
 * <p>
 * <strong>Datos propios:</strong> usuarios, usuario de apoyo y filas de
 * {@code archivo_bloqueo} se identifican con un token único por ejecución. La limpieza borra
 * exclusivamente por los IDs capturados al crearlos; nunca por patrones {@code LIKE}.</p>
 *
 * <p>
 * <strong>Bloqueos:</strong> se comprueba en {@code performance_schema.data_locks} que los
 * bloqueos InnoDB de agenda quedan libres tras confirmar o revertir. La prueba nunca libera
 * bloqueos pertenecientes a otras sesiones.</p>
 *
 * <p>
 * <strong>Ejecución:</strong> debe ejecutarse con {@code forkCount=0}, porque los hilos de
 * trabajo reutilizan el contexto de Spring del hilo del test y surefire enmascara las
 * variables de entorno en los procesos hijos.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Import(CitasServiceConcurrencyIntegrationTest.AlternativePathDependencies.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 5, unit = TimeUnit.MINUTES)
class CitasServiceConcurrencyIntegrationTest {

    private static final String BASE_EXCLUSIVA = "hAIr_test";
    private static final ZoneId ZONA = ZoneId.of("Europe/Madrid");
    private static final int HILOS = 2;
    private static final int DURACION_CITA_MINUTOS = 40;

    /** Copia de los inicios de HorarioCitas; la clase de producción no los expone. */
    private static final List<LocalTime> INICIOS = List.of(
            LocalTime.of(10, 0), LocalTime.of(10, 40), LocalTime.of(11, 20),
            LocalTime.of(12, 0), LocalTime.of(12, 40), LocalTime.of(15, 30),
            LocalTime.of(16, 10), LocalTime.of(16, 50), LocalTime.of(17, 30),
            LocalTime.of(18, 10), LocalTime.of(18, 50));

    @Autowired
    private CitasService citasService;

    @Autowired
    private CitaService citaServiceAlternativo;

    @Autowired
    private HikariDataSource dataSource;

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    private ExecutorService ejecutor;

    private final AtomicInteger secuencia = new AtomicInteger();

    /** Token único de esta ejecución, base de todos los identificadores propios. */
    private String ejecucion;

    /** IDs de los {@code archivo_bloqueo} creados por esta ejecución. */
    private final List<Long> archivosCreados = new ArrayList<>();

    /** ID del usuario de apoyo creado por esta ejecución. */
    private Long usuarioApoyoId;

    /** IDs de los usuarios creados por esta ejecución. */
    private final List<Long> usuariosCreados = new ArrayList<>();

    /** Fechas cuyos bloqueos de agenda pudo crear esta ejecución. */
    private final Set<LocalDate> fechasAgendaCreadas = ConcurrentHashMap.newKeySet();

    static boolean esBaseExclusivaDePruebas(String base) {
        return BASE_EXCLUSIVA.equals(base);
    }

    @BeforeAll
    void comprobarBaseExclusivaDePruebas() throws SQLException {
        String base = nombreBaseConfigurada();
        Assumptions.assumeTrue(esBaseExclusivaDePruebas(base),
                () -> "CitasServiceConcurrencyIntegrationTest escribe datos de prueba y solo se "
                + "ejecuta sobre la base exclusiva '" + BASE_EXCLUSIVA
                + "'. Base configurada: '" + base + "'.");
        assertTrue(AopUtils.isAopProxy(citasService),
                "Las operaciones deben invocar el servicio a través del proxy transaccional de Spring");
        assertTrue(dataSource.getMaximumPoolSize() >= HILOS,
                "El pool debe permitir una conexión independiente por hilo concurrente");
        comprobarBaseDePruebasVacia();
        ejecucion = UUID.randomUUID().toString();
        crearUsuarioDeApoyo();
    }

    @BeforeEach
    void prepararEjecutor() {
        ejecutor = Executors.newFixedThreadPool(HILOS);
    }

    @AfterEach
    void cerrarEjecutor() throws InterruptedException {
        if (ejecutor == null) {
            return;
        }
        ejecutor.shutdown();
        if (!ejecutor.awaitTermination(30, TimeUnit.SECONDS)) {
            ejecutor.shutdownNow();
            if (!ejecutor.awaitTermination(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Los hilos de integración no terminaron de forma segura");
            }
        }
    }

    @AfterAll
    void limpiarDatosPropios() throws SQLException {
        Assumptions.assumeTrue(esBaseExclusivaDePruebas(nombreBaseConfigurada()),
                "Se omite la limpieza: la URL configurada no apunta a la base exclusiva de pruebas.");
        Assumptions.assumeTrue(esBaseExclusivaDePruebas(nombreDeBase()),
                "Se omite la limpieza: la base configurada no es exclusiva de pruebas.");
        limpiarArchivosCreados();
        limpiarUsuariosCreados();
        assertEquals(0, bloqueosAgendaActivos(),
                "La ejecución dejó bloqueos InnoDB de agenda activos");
        limpiarFechasAgenda();
        comprobarBaseDePruebasVacia();
    }

    // ------------------------------------------------------------------
    // Escenario 1: dos reservas simultáneas del mismo hueco
    // ------------------------------------------------------------------

    @Test
    void dosReservasSimultaneasDelMismoHuecoNoCreanCitasDuplicadas() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        List<Long> usuarios = List.of(crearUsuario(), crearUsuario());
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();

        List<Resultado> resultados = ejecutarSimultaneamente(usuarios, inicio);

        long exitos = resultados.stream().filter(Resultado::correcta).count();
        long conflictos = resultados.stream()
                .filter(resultado -> esConflictoDeNegocio(resultado.error()))
                .count();

        assertTrue(exitos == 1 && conflictos == 1,
                () -> "Se esperaba una reserva correcta y un conflicto, pero fueron: " + describir(resultados));
        CitaResponse reserva = resultados.stream()
                .filter(Resultado::correcta)
                .map(Resultado::respuesta)
                .findFirst()
                .orElseThrow();

        List<Row> delHueco = citasDelHueco(inicio);
        assertEquals(1, delHueco.size(), "El hueco debe ocuparlo exactamente una cita CONFIRMADA");
        assertEquals(1, count("SELECT COUNT(*) FROM cita WHERE inicio", inicio),
                "No deben existir citas ocultas adicionales para el mismo inicio");
        assertEquals(reserva.id(), delHueco.getFirst().id());
        assertEquals("CONFIRMADA", delHueco.getFirst().estado());
        assertEquals(inicio.plusMinutes(DURACION_CITA_MINUTOS), delHueco.getFirst().fin());
        assertEquals(0, bloqueosAgendaActivos(),
                "Las transacciones concurrentes deben liberar sus bloqueos de agenda");

        long citasTotales = 0;
        for (Long usuario : usuarios) {
            citasTotales += todasLasCitasDelUsuario(usuario).size();
        }
        assertEquals(1, citasTotales, "Ningun usuario debe quedarse con una cita duplicada");
    }

    // ------------------------------------------------------------------
    // Escenario 2: dos reservas simultáneas del mismo usuario en huecos distintos
    // ------------------------------------------------------------------

    @Test
    void dosReservasSimultaneasDelMismoUsuarioEnHuecosDistintosSoloPermitenUna() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        List<LocalDateTime> huecos = proximosDosHuecosDeLunesAViernesLibres();

        List<Resultado> resultados = ejecutarSimultaneamente(List.of(usuario, usuario), huecos);

        long exitos = resultados.stream().filter(Resultado::correcta).count();
        long conflictos = resultados.stream()
                .filter(resultado -> esConflictoDeNegocio(resultado.error()))
                .count();

        assertTrue(exitos == 1 && conflictos == 1,
                () -> "Un usuario solo puede tener una cita futura confirmada: " + describir(resultados));
        List<Row> citas = todasLasCitasDelUsuario(usuario);
        assertEquals(1, citas.size(), "El usuario no puede quedar con dos citas futuras confirmadas");
        assertEquals("CONFIRMADA", citas.getFirst().estado());

        long totalEnLosDosHuecos = 0;
        for (LocalDateTime hueco : huecos) {
            totalEnLosDosHuecos += citasDelHueco(hueco).size();
        }
        assertEquals(1, totalEnLosDosHuecos,
                "Solo el hueco de la reserva aceptada debe quedar ocupado");
        assertEquals(1, count("SELECT COUNT(*) FROM cita WHERE usuario_id", usuario),
                "No debe quedar ninguna cita oculta adicional del usuario");

        assertEquals(0, bloqueosAgendaActivos(),
                "Las transacciones concurrentes deben liberar sus bloqueos de agenda");
    }

    @Test
    void elFlujoAlternativoYElPrincipalNoReservanElMismoHueco() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        List<Long> usuarios = List.of(crearUsuario(), crearUsuario());
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();
        fechasAgendaCreadas.add(inicio.toLocalDate());

        List<Resultado> resultados = lanzarSimultaneamente(2, indice -> {
            Long usuarioId = usuarios.get(indice);
            if (indice == 0) {
                return citasService.reservar(
                        usuarioId, new ReservaRequest(inicio.toLocalDate(), inicio.toLocalTime()));
            }
            es.hair.backend.citas.dto.CitaResponse respuesta =
                    citaServiceAlternativo.crearParaCliente(
                            usuarioId, new CrearCitaRequest(inicio.toLocalDate(), inicio.toLocalTime()));
            return new CitaResponse(
                    respuesta.id(),
                    respuesta.inicio(),
                    respuesta.fin(),
                    respuesta.estado().name(),
                    respuesta.cancelable(),
                    respuesta.limiteCancelacion());
        });

        assertEquals(1, resultados.stream().filter(Resultado::correcta).count(),
                () -> "Los dos servicios deben compartir el bloqueo del hueco: " + describir(resultados));
        assertEquals(1, resultados.stream().filter(resultado ->
                        esConflictoDeNegocio(resultado.error())
                                || resultado.error() instanceof es.hair.backend.citas.exception.HuecoNoDisponibleException)
                        .count(),
                () -> "El servicio perdedor debe informar un conflicto de disponibilidad: "
                        + describir(resultados));
        assertEquals(1, citasDelHueco(inicio).size(),
                "Los dos servicios no pueden confirmar citas solapadas");
        assertEquals(0, bloqueosAgendaActivos(),
                "Los dos servicios deben liberar los bloqueos InnoDB al finalizar");
    }

    @Test
    void losDosFlujosSerializanReservasDistintasDelMismoUsuario() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        List<LocalDateTime> huecos = proximosDosHuecosDeLunesAViernesLibres();
        fechasAgendaCreadas.add(huecos.get(0).toLocalDate());
        fechasAgendaCreadas.add(huecos.get(1).toLocalDate());

        List<Resultado> resultados = lanzarSimultaneamente(2, indice -> {
            LocalDateTime inicio = huecos.get(indice);
            if (indice == 0) {
                return citasService.reservar(
                        usuario, new ReservaRequest(inicio.toLocalDate(), inicio.toLocalTime()));
            }
            es.hair.backend.citas.dto.CitaResponse respuesta =
                    citaServiceAlternativo.crearParaCliente(
                            usuario, new CrearCitaRequest(inicio.toLocalDate(), inicio.toLocalTime()));
            return new CitaResponse(
                    respuesta.id(),
                    respuesta.inicio(),
                    respuesta.fin(),
                    respuesta.estado().name(),
                    respuesta.cancelable(),
                    respuesta.limiteCancelacion());
        });

        assertEquals(1, resultados.stream().filter(Resultado::correcta).count(),
                () -> "Solo una transacción puede crear la cita futura del usuario: "
                        + describir(resultados));
        assertEquals(1, resultados.stream().filter(resultado ->
                        esConflictoDeNegocio(resultado.error())
                                || resultado.error() instanceof es.hair.backend.citas.exception.CitaFuturaExistenteException)
                        .count(),
                () -> "El segundo servicio debe detectar la cita futura: " + describir(resultados));
        assertEquals(1, todasLasCitasDelUsuario(usuario).size(),
                "El usuario no puede quedar con reservas de ambos flujos");
        assertEquals(0, bloqueosAgendaActivos(),
                "Los dos servicios deben liberar los bloqueos InnoDB al finalizar");
    }

    @Test
    void losDosFlujosSerializanLaCancelacionDeLaMismaCita() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();
        CitaResponse creada = reservar(usuario, inicio);

        List<Resultado> resultados = lanzarSimultaneamente(2, indice -> {
            if (indice == 0) {
                return citasService.cancelar(usuario, creada.id());
            }
            es.hair.backend.citas.dto.CitaResponse respuesta =
                    citaServiceAlternativo.cancelarPorCliente(usuario, creada.id());
            return new CitaResponse(
                    respuesta.id(),
                    respuesta.inicio(),
                    respuesta.fin(),
                    respuesta.estado().name(),
                    respuesta.cancelable(),
                    respuesta.limiteCancelacion());
        });

        assertEquals(1, resultados.stream().filter(Resultado::correcta).count(),
                () -> "Solo una cancelación debe cambiar el estado: " + describir(resultados));
        assertEquals(1, resultados.stream().filter(resultado ->
                        esConflictoDeNegocio(resultado.error())
                                || resultado.error() instanceof es.hair.backend.citas.exception.CitaNoCancelableException)
                        .count(),
                () -> "El segundo flujo debe detectar que la cita ya fue cancelada: "
                        + describir(resultados));
        List<Row> citas = citasDelHueco(inicio);
        assertEquals(1, citas.size(), "La cita cancelada debe conservarse en el historial");
        assertEquals("CANCELADA", citas.getFirst().estado());
        assertEquals(0, bloqueosAgendaActivos(),
                "Los dos servicios deben liberar los bloqueos InnoDB al finalizar");
    }

    // ------------------------------------------------------------------
    // Escenario 3: dos cancelaciones simultáneas de la misma cita
    // ------------------------------------------------------------------

    @Test
    void dosCancelacionesSimultaneasDeLaMismaCitaSoloCancelanUnaVez() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();
        CitaResponse cita = reservar(usuario, inicio);

        List<Resultado> resultados = ejecutarSimultaneamenteCancelaciones(List.of(usuario, usuario), cita.id());

        long exitos = resultados.stream().filter(Resultado::correcta).count();
        long conflictos = resultados.stream()
                .filter(resultado -> esConflictoDeNegocio(resultado.error()))
                .count();

        assertTrue(exitos == 1 && conflictos == 1,
                () -> "Solo una cancelacion puede modificar la cita: " + describir(resultados));
        assertEquals("CANCELADA",
                resultados.stream().filter(Resultado::correcta)
                        .map(Resultado::respuesta).findFirst().orElseThrow().estado());

        List<Row> filas = citasDelHueco(inicio);
        assertEquals(1, filas.size(), "La cita no se borra: debe quedar su historica");
        assertEquals(cita.id(), filas.getFirst().id());
        assertEquals("CANCELADA", filas.getFirst().estado());
        assertEquals(1, count("SELECT COUNT(*) FROM cita WHERE id", cita.id()),
                "No deben crearse filas adicionales al cancelar");
    }

    // ------------------------------------------------------------------
    // Escenario 4: bloqueo InnoDB liberado tras confirmar la transacción
    // ------------------------------------------------------------------

    @Test
    void elBloqueoDeAgendaSeLiberaTrasConfirmarLaTransaccion() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();

        reservar(usuario, inicio);

        assertEquals(0, bloqueosAgendaActivos(),
                "Tras confirmar la transacción deben quedar libres los bloqueos InnoDB");
        assertEquals(1, count("SELECT COUNT(*) FROM agenda_dia_lock WHERE fecha", inicio.toLocalDate()),
                "La fila idempotente de agenda debe persistir después del commit");
        assertEquals(1, count("SELECT COUNT(*) FROM cita WHERE inicio", inicio),
                "La reserva confirmada debe persistir exactamente una cita");
    }

    // ------------------------------------------------------------------
    // Escenario 5: bloqueo InnoDB liberado tras revertir la transacción
    // ------------------------------------------------------------------

    @Test
    void elBloqueoDeAgendaSeLiberaTrasRevertirLaTransaccion() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();
        CitaResponse cita = reservar(usuario, inicio);
        LocalDate siguienteFecha = inicio.plusDays(1).toLocalDate();
        int locksFechaSiguienteAntes = count(
                "SELECT COUNT(*) FROM agenda_dia_lock WHERE fecha", siguienteFecha);

        // Una segunda reserva del mismo usuario con cita futura confirmada adquiere sus
        // bloqueos y revierte la transaccion al lanzar 409.
        CitasException conflicto = org.junit.jupiter.api.Assertions.assertThrows(
                CitasException.class, () -> reservar(usuario, inicio.plusDays(1)));
        assertEquals(HttpStatus.CONFLICT, conflicto.status());

        assertEquals(0, bloqueosAgendaActivos(),
                "Tras revertir la transacción deben quedar libres los bloqueos InnoDB");
        assertEquals(locksFechaSiguienteAntes,
                count("SELECT COUNT(*) FROM agenda_dia_lock WHERE fecha", siguienteFecha),
                "El rollback debe deshacer la fila de agenda creada por la transacción fallida");

        List<Row> filas = citasDelHueco(inicio);
        assertEquals(1, filas.size(), "El rollback no debe dejar citas parciales");
        assertEquals(cita.id(), filas.getFirst().id());
        assertEquals("CONFIRMADA", filas.getFirst().estado());
    }

    // ------------------------------------------------------------------
    // Invocaciones al servicio productivo
    // ------------------------------------------------------------------

    private CitaResponse reservar(Long usuarioId, LocalDateTime inicio) {
        fechasAgendaCreadas.add(inicio.toLocalDate());
        return citasService.reservar(
                usuarioId, new ReservaRequest(inicio.toLocalDate(), inicio.toLocalTime()));
    }

    private CitaResponse cancelar(Long usuarioId, long citaId) {
        fechasAgendaCreadas.add(inicioDeCita(usuarioId, citaId).toLocalDate());
        return citasService.cancelar(usuarioId, citaId);
    }

    private LocalDateTime inicioDeCita(long usuarioId, long citaId) {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT inicio FROM cita WHERE id = ? AND usuario_id = ?")) {
            statement.setLong(1, citaId);
            statement.setLong(2, usuarioId);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new IllegalStateException("La cita de prueba no existe antes de cancelarla");
                }
                return resultSet.getObject(1, LocalDateTime.class);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudo identificar la fecha de la cita de prueba", e);
        }
    }

    // ------------------------------------------------------------------
    // Ejecucion concurrente con transacciones independientes
    // ------------------------------------------------------------------

    private List<Resultado> ejecutarSimultaneamente(List<Long> usuarios, List<LocalDateTime> huecos)
            throws Exception {
        return lanzarSimultaneamente(usuarios.size(), indice -> {
            LocalDateTime inicio = huecos.get(indice);
            return reservar(usuarios.get(indice), inicio);
        });
    }

    private List<Resultado> ejecutarSimultaneamente(List<Long> usuarios, LocalDateTime inicio)
            throws Exception {
        return ejecutarSimultaneamente(usuarios, List.of(inicio, inicio));
    }

    private List<Resultado> ejecutarSimultaneamenteCancelaciones(List<Long> usuarios, long citaId)
            throws Exception {
        return lanzarSimultaneamente(usuarios.size(), indice
                -> cancelar(usuarios.get(indice), citaId));
    }

    @FunctionalInterface
    private interface Operacion {

        CitaResponse ejecutar(int indice);
    }

    /**
     * Lanza todas las operaciones a la vez desde hilos distintos. El servicio inicia una
     * transacción mediante su proxy Spring y el gestor vincula una conexión a cada hilo.
     */
    private List<Resultado> lanzarSimultaneamente(int participantes, Operacion operacion)
            throws Exception {
        CyclicBarrier barrera = new CyclicBarrier(participantes);
        CountDownLatch listos = new CountDownLatch(participantes);
        Set<Long> hilos = ConcurrentHashMap.newKeySet();
        List<Future<Resultado>> futuros = new ArrayList<>();
        for (int indice = 0; indice < participantes; indice++) {
            int posicion = indice;
            futuros.add(ejecutor.submit(() -> {
                hilos.add(Thread.currentThread().getId());
                listos.countDown();
                if (!listos.await(30, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Los hilos de la prueba no arrancaron a tiempo");
                }
                barrera.await(30, TimeUnit.SECONDS);
                assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager
                                .isActualTransactionActive(),
                        "Cada hilo debe comenzar fuera de una transacción heredada");
                try {
                    return new Resultado(operacion.ejecutar(posicion), null);
                } catch (RuntimeException error) {
                    return new Resultado(null, error);
                } finally {
                    assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager
                                    .isActualTransactionActive(),
                            "La transacción del servicio debe finalizar en el mismo hilo");
                }
            }));
        }

        AtomicInteger maxConexionesActivas = new AtomicInteger();
        while (futuros.stream().anyMatch(futuro -> !futuro.isDone())) {
            maxConexionesActivas.accumulateAndGet(
                    dataSource.getHikariPoolMXBean().getActiveConnections(), Math::max);
            Thread.sleep(2);
        }
        List<Resultado> resultados = new ArrayList<>();
        for (Future<Resultado> futuro : futuros) {
            resultados.add(futuro.get(60, TimeUnit.SECONDS));
        }
        assertEquals(participantes, hilos.size(),
                "Cada operacion concurrente debe ejecutarse en un hilo distinto");
        assertTrue(maxConexionesActivas.get() >= participantes,
                "Las transacciones concurrentes deben usar conexiones independientes del pool");
        return resultados;
    }

    private record Resultado(CitaResponse respuesta, Throwable error) {

        boolean correcta() {
            return error == null && respuesta != null;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AlternativePathDependencies {

        @Bean
        @Primary
        DisponibilidadConsulta disponibilidadConsulta(CitasService citasService) {
            return inicio -> citasService.huecosDisponibles(inicio.toLocalDate())
                    .contains(inicio.toLocalTime());
        }

        @Bean
        @Primary
        UsuarioConsulta usuarioConsulta(UsuarioDao usuarioDao) {
            return new UsuarioConsulta() {
                @Override
                public Optional<UsuarioActivoParaCita> obtenerUsuarioActivoParaCita(Long usuarioId) {
                    return usuarioDao.buscarPorId(usuarioId)
                            .filter(Usuario::activo)
                            .map(usuario -> new UsuarioActivoParaCita(usuario.id()));
                }

                @Override
                public Map<Long, DatosClienteCita> obtenerDatosClientesPorIds(Set<Long> usuarioIds) {
                    return usuarioIds.stream()
                            .map(usuarioDao::buscarPorId)
                            .flatMap(Optional::stream)
                            .collect(java.util.stream.Collectors.toUnmodifiableMap(
                                    Usuario::id,
                                    usuario -> new DatosClienteCita(
                                            usuario.id(),
                                            usuario.nombre(),
                                            usuario.apellidos(),
                                            usuario.telefono(),
                                            usuario.email())));
                }
            };
        }
    }

    private static boolean esConflictoDeNegocio(Throwable error) {
        return error instanceof CitasException citas && citas.status() == HttpStatus.CONFLICT;
    }

    private static String describir(List<Resultado> resultados) {
        StringBuilder texto = new StringBuilder();
        for (int i = 0; i < resultados.size(); i++) {
            Resultado resultado = resultados.get(i);
            texto.append("\n  [").append(i).append("] ");
            texto.append(resultado.correcta()
                    ? "OK cita=" + resultado.respuesta().id()
                    : resultado.error().getClass().getSimpleName() + ": " + resultado.error().getMessage());
        }
        return texto.toString();
    }

    // ------------------------------------------------------------------
    // Lectura del estado persistido (conexiones independientes)
    // ------------------------------------------------------------------

    private record Row(long id, long usuarioId, LocalDateTime inicio, LocalDateTime fin, String estado) {

    }

    private List<Row> citasDelHueco(LocalDateTime inicio) throws SQLException {
        List<Row> filas = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT id, usuario_id, inicio, fin, estado
                     FROM cita
                     WHERE inicio = ?
                     ORDER BY id
                     """)) {
            statement.setObject(1, inicio);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    filas.add(mapearCita(resultSet));
                }
            }
        }
        return filas;
    }

    private List<Row> todasLasCitasDelUsuario(Long usuarioId) throws SQLException {
        List<Row> filas = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT id, usuario_id, inicio, fin, estado
                     FROM cita
                     WHERE usuario_id = ?
                     ORDER BY id
                     """)) {
            statement.setLong(1, usuarioId);
            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    filas.add(mapearCita(resultSet));
                }
            }
        }
        return filas;
    }

    private static Row mapearCita(ResultSet resultSet) throws SQLException {
        return new Row(
                resultSet.getLong("id"),
                resultSet.getLong("usuario_id"),
                resultSet.getObject("inicio", LocalDateTime.class),
                resultSet.getObject("fin", LocalDateTime.class),
                resultSet.getString("estado"));
    }

    private int count(String prefijo, Object valor) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(prefijo + " = ?")) {
            statement.setObject(1, valor);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("La consulta de conteo no devolvio resultados");
                }
                return resultSet.getInt(1);
            }
        }
    }

    private int bloqueosAgendaActivos() throws SQLException {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*)
                     FROM performance_schema.data_locks
                     WHERE OBJECT_SCHEMA = DATABASE()
                       AND OBJECT_NAME = 'agenda_dia_lock'
                       AND LOCK_STATUS = 'GRANTED'
                     """);
             ResultSet resultSet = statement.executeQuery()) {
            if (!resultSet.next()) {
                throw new SQLException("No se pudo comprobar el estado de los bloqueos InnoDB");
            }
            return resultSet.getInt(1);
        }
    }

    // ------------------------------------------------------------------
    // Datos propios de la prueba
    // ------------------------------------------------------------------

    private Long crearUsuario() throws SQLException {
        String unico = siguienteIdentificador();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO usuario (nombre, apellidos, email, firebase_uid, estado)
                     VALUES (?, ?, ?, ?, 'ACTIVO')
                     """, PreparedStatement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, "Concurrencia");
            statement.setString(2, "Test");
            statement.setString(3, "citas-concurrencia-" + unico + "@example.invalid");
            statement.setString(4, "citas-concurrencia-" + unico);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("La creacion del usuario de prueba no devolvio ID");
                }
                Long id = keys.getLong(1);
                usuariosCreados.add(id);
                return id;
            }
        }
    }

    /**
     * Crea el usuario de apoyo de esta ejecucion para que {@code archivo_bloqueo.admin_id}
     * apunte a un ID valido. Si su {@code firebase_uid} ya existiera, la prueba falla: nunca
     * reutiliza un usuario ajeno.
     */
    private void crearUsuarioDeApoyo() throws SQLException {
        String unico = ejecucion + "-apoyo";
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     INSERT INTO usuario (nombre, apellidos, email, firebase_uid, rol, estado)
                     VALUES ('Concurrencia', 'Apoyo', ?, ?, 'CLIENTE', 'ACTIVO')
                     """, PreparedStatement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, "citas-concurrencia-" + unico + "@example.invalid");
            statement.setString(2, "citas-concurrencia-" + unico);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("La creacion del usuario de apoyo no devolvio ID");
                }
                usuarioApoyoId = keys.getLong(1);
            }
        } catch (SQLException e) {
            if (e.getErrorCode() == 1062) {
                throw new SQLException(
                        "Ya existe un usuario de apoyo con el token de esta ejecucion; "
                        + "la prueba no reutiliza datos de otra ejecucion.", e);
            }
            throw e;
        }
    }

    private String siguienteIdentificador() {
        return ejecucion + "-" + secuencia.incrementAndGet();
    }

    /**
     * El flujo principal solo ofrece fines de semana si existe una plantilla mensual. Se crean
     * filas propias para el mes actual y el siguiente, con IDs capturados para su limpieza.
     */
    private void asegurarArchivoBloqueoDelMesActualYSiguiente() throws SQLException {
        LocalDate hoy = LocalDate.now(ZONA);
        for (int salto = 0; salto <= 1; salto++) {
            LocalDate fecha = hoy.plusMonths(salto);
            String nombreUnico = "concurrencia-test-" + siguienteIdentificador() + ".txt";
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement("""
                         INSERT INTO archivo_bloqueo
                             (admin_id, nombre_original, nombre_almacenado, tamano_bytes,
                              hash_sha256, mes, anio, dias_importados)
                         VALUES (?, ?, ?, 0, REPEAT('0', 64), ?, ?, 0)
                         """, PreparedStatement.RETURN_GENERATED_KEYS)) {
                statement.setLong(1, usuarioApoyoId);
                statement.setString(2, "concurrencia-test.txt");
                statement.setString(3, nombreUnico);
                statement.setInt(4, fecha.getMonthValue());
                statement.setInt(5, fecha.getYear());
                statement.executeUpdate();
                try (ResultSet keys = statement.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new SQLException("La creacion del archivo de plantilla no devolvio ID");
                    }
                    archivosCreados.add(keys.getLong(1));
                }
            } catch (SQLException e) {
                if (e.getErrorCode() == 1062) {
                    throw new SQLException(
                            "Ya existe una plantilla para el mes " + fecha
                            + "; la prueba no reutiliza datos de otra ejecucion.", e);
                }
                throw e;
            }
        }
    }

    private void limpiarArchivosCreados() throws SQLException {
        for (Long archivoId : archivosCreados) {
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                         "DELETE FROM archivo_bloqueo WHERE id = ?")) {
                statement.setLong(1, archivoId);
                statement.executeUpdate();
            }
        }
        archivosCreados.clear();
    }

    private void limpiarUsuariosCreados() throws SQLException {
        for (Long usuarioId : usuariosCreados) {
            try (Connection connection = dataSource.getConnection()) {
                try (PreparedStatement citas = connection.prepareStatement(
                        "DELETE FROM cita WHERE usuario_id = ?")) {
                    citas.setLong(1, usuarioId);
                    citas.executeUpdate();
                }
                try (PreparedStatement usuarios = connection.prepareStatement(
                        "DELETE FROM usuario WHERE id = ?")) {
                    usuarios.setLong(1, usuarioId);
                    usuarios.executeUpdate();
                }
            }
        }
        usuariosCreados.clear();
        if (usuarioApoyoId != null) {
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                         "DELETE FROM usuario WHERE id = ?")) {
                statement.setLong(1, usuarioApoyoId);
                statement.executeUpdate();
            }
            usuarioApoyoId = null;
        }
    }

    private void limpiarFechasAgenda() throws SQLException {
        for (LocalDate fecha : fechasAgendaCreadas) {
            try (Connection connection = dataSource.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                         "DELETE FROM agenda_dia_lock WHERE fecha = ?")) {
                statement.setObject(1, fecha);
                statement.executeUpdate();
            }
        }
        fechasAgendaCreadas.clear();
    }

    private LocalDateTime proximoHuecoDeLunesAViernesLibre() throws SQLException {
        return proximosDosHuecosDeLunesAViernesLibres().getFirst();
    }

    private List<LocalDateTime> proximosDosHuecosDeLunesAViernesLibres() throws SQLException {
        LocalDate hoy = LocalDate.now(ZONA);
        List<LocalDateTime> huecos = new ArrayList<>();
        for (int salto = 0; salto < 60 && huecos.size() < 2; salto++) {
            LocalDate fecha = hoy.plusDays(salto);
            if (fecha.getDayOfWeek().getValue() > 5) {
                continue;
            }
            for (LocalTime hora : INICIOS) {
                LocalDateTime inicio = fecha.atTime(hora);
                if (citasDelHueco(inicio).isEmpty()) {
                    huecos.add(inicio);
                    if (huecos.size() == 2) {
                        return huecos;
                    }
                }
            }
        }
        fail("No hay dos huecos libres de lunes a viernes para ejecutar la prueba de concurrencia");
        return List.of();
    }

    // ------------------------------------------------------------------
    // Guardas de seguridad de base de datos
    // ------------------------------------------------------------------

    private String nombreDeBase() throws SQLException {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            String catalogo = connection.getCatalog();
            String configurada = nombreBaseConfigurada();
            if (catalogo == null || !catalogo.equalsIgnoreCase(configurada)) {
                throw new SQLException("El catálogo conectado no coincide con la base configurada para la prueba");
            }
            return configurada;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private String nombreBaseConfigurada() {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^jdbc:mysql://[^/]+/([^?]+)")
                .matcher(datasourceUrl);
        if (!matcher.find()) {
            throw new IllegalStateException("La URL JDBC no contiene un nombre de base de datos");
        }
        return matcher.group(1);
    }

    private void comprobarBaseDePruebasVacia() throws SQLException {
        List<String> tablasConDatos = new ArrayList<>();
        List<String> tablas = List.of(
                "usuario",
                "reserva_correo",
                "correo_reserva_activa",
                "archivo_bloqueo",
                "dia_bloqueado",
                "agenda_dia_lock",
                "cita",
                "bloqueo_horario",
                "usuario_eliminacion_pendiente");
        try (Connection connection = dataSource.getConnection()) {
            for (String tabla : tablas) {
                try (PreparedStatement statement =
                             connection.prepareStatement("SELECT COUNT(*) FROM " + tabla);
                     ResultSet resultSet = statement.executeQuery()) {
                    if (!resultSet.next()) {
                        throw new SQLException("No se pudo comprobar el contenido de " + tabla);
                    }
                    if (resultSet.getLong(1) != 0) {
                        tablasConDatos.add(tabla);
                    }
                }
            }
        }
        if (!tablasConDatos.isEmpty()) {
            throw new IllegalStateException(
                    "La base hAIr_test debe estar aislada y vacía antes de ejecutar la prueba. "
                    + "Tablas con datos preexistentes: " + tablasConDatos);
        }
    }
}
