package es.hair.backend.citas;

import es.hair.backend.citas.CitasDtos.CitaResponse;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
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
import java.util.Locale;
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
 * <strong>Transacciones:</strong> cada participante concurrente abre su propia transacción
 * mediante un {@link TransactionTemplate} con {@code PROPAGATION_REQUIRES_NEW}. La clase de
 * test no es transaccional, así que ninguna operación hereda la transacción del test. El
 * código de reserva y cancelación replica el orden de operaciones de {@code CitasService}
 * sobre {@link CitasDao}, usando el mismo SQL de producción.</p>
 *
 * <p>
 * <strong>Datos propios:</strong> usuarios, usuario de apoyo y filas de
 * {@code archivo_bloqueo} se identifican con un token único por ejecución. La limpieza borra
 * exclusivamente por los IDs capturados al crearlos; nunca por patrones {@code LIKE}.</p>
 *
 * <p>
 * <strong>Bloqueos:</strong> se comprueba con {@code IS_FREE_LOCK} que los nombres de bloqueo
 * de los huecos usados quedan libres tras confirmar o revertir. La prueba no libera bloqueos
 * de otras sesiones: la liberación corresponde al código de producción.</p>
 *
 * <p>
 * <strong>Ejecución:</strong> debe ejecutarse con {@code forkCount=0}, porque los hilos de
 * trabajo reutilizan el contexto de Spring del hilo del test y surefire enmascara las
 * variables de entorno en los procesos hijos.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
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
    private CitasDao citasDao;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transaccion;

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

    /** Identidades de las conexiones usadas por las operaciones concurrentes de cada test. */
    private final Set<Integer> conexionesUsadas = ConcurrentHashMap.newKeySet();

    static boolean esBaseExclusivaDePruebas(String base) {
        return BASE_EXCLUSIVA.equals(base);
    }

    @BeforeAll
    void comprobarBaseExclusivaDePruebas() throws SQLException {
        String base = nombreDeBase();
        Assumptions.assumeTrue(esBaseExclusivaDePruebas(base),
                () -> "CitasServiceConcurrencyIntegrationTest escribe datos de prueba y solo se "
                + "ejecuta sobre la base exclusiva '" + BASE_EXCLUSIVA
                + "'. Base configurada: '" + base + "'.");
        ejecucion = UUID.randomUUID().toString();
        crearUsuarioDeApoyo();
    }

    @BeforeEach
    void prepararEjecutor() {
        transaccion = new TransactionTemplate(transactionManager);
        transaccion.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        ejecutor = Executors.newFixedThreadPool(HILOS);
        conexionesUsadas.clear();
    }

    @AfterEach
    void cerrarEjecutor() throws InterruptedException {
        if (ejecutor == null) {
            return;
        }
        ejecutor.shutdownNow();
        ejecutor.awaitTermination(30, TimeUnit.SECONDS);
    }

    @AfterAll
    void limpiarDatosPropios() throws SQLException {
        Assumptions.assumeTrue(esBaseExclusivaDePruebas(nombreDeBase()),
                "Se omite la limpieza: la base configurada no es exclusiva de pruebas.");
        limpiarArchivosCreados();
        limpiarUsuariosCreados();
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
        assertEquals(HILOS, conexionesUsadas.size(),
                "Cada operacion concurrente debe usar una conexion propia");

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
        assertEquals(HILOS, conexionesUsadas.size(),
                "Cada operacion concurrente debe usar una conexion propia");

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

        // Tras completarse ambas transacciones, ninguno de los dos huecos debe seguir bloqueado.
        for (LocalDateTime hueco : huecos) {
            List<String> ocupados = nombresDeReservaOcupados(hueco);
            assertTrue(ocupados.isEmpty(),
                    () -> "Ningun hueco usado debe quedar bloqueado: " + ocupados);
        }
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
        assertEquals(HILOS, conexionesUsadas.size(),
                "Cada cancelacion concurrente debe usar una conexion propia");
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
    // Escenario 4: bloqueo GET_LOCK liberado tras confirmar la transacción
    // ------------------------------------------------------------------

    @Test
    void elBloqueoAsesoradoSeLiberaTrasConfirmarLaTransaccion() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();

        reservar(usuario, inicio);

        List<String> ocupados = nombresDeReservaOcupados(inicio);
        assertTrue(ocupados.isEmpty(),
                () -> "Tras confirmar la transaccion deben quedar libres los bloqueos del hueco: "
                + ocupados);
        assertEquals(1, count("SELECT COUNT(*) FROM cita WHERE inicio", inicio),
                "La reserva confirmada debe persistir exactamente una cita");
    }

    // ------------------------------------------------------------------
    // Escenario 5: bloqueo GET_LOCK liberado tras revertir la transacción
    // ------------------------------------------------------------------

    @Test
    void elBloqueoAsesoradoSeLiberaTrasRevertirLaTransaccion() throws Exception {
        asegurarArchivoBloqueoDelMesActualYSiguiente();
        Long usuario = crearUsuario();
        LocalDateTime inicio = proximoHuecoDeLunesAViernesLibre();
        CitaResponse cita = reservar(usuario, inicio);

        // Una segunda reserva del mismo usuario con cita futura confirmada adquiere sus
        // bloqueos y revierte la transaccion al lanzar 409.
        CitasException conflicto = org.junit.jupiter.api.Assertions.assertThrows(
                CitasException.class, () -> reservar(usuario, inicio.plusDays(1)));
        assertEquals(HttpStatus.CONFLICT, conflicto.status());

        List<String> ocupados = nombresDeReservaOcupados(inicio);
        assertTrue(ocupados.isEmpty(),
                () -> "Tras revertir la transaccion no deben quedar bloqueos propios: " + ocupados);

        List<Row> filas = citasDelHueco(inicio);
        assertEquals(1, filas.size(), "El rollback no debe dejar citas parciales");
        assertEquals(cita.id(), filas.getFirst().id());
        assertEquals("CONFIRMADA", filas.getFirst().estado());
    }

    // ------------------------------------------------------------------
    // Operaciones equivalentes a CitasService (mismo SQL de produccion)
    // ------------------------------------------------------------------

    /**
     * Replica {@code CitasService.reservar} dentro de una transaccion propia: comprueba cita
     * futura confirmada, valida disponibilidad e inserta la cita de 40 minutos.
     */
    private CitaResponse reservar(Long usuarioId, LocalDateTime inicio) {
        return transaccion.execute(status -> {
            try {
                Connection conexion = DataSourceUtils.getConnection(dataSource);
                conexionesUsadas.add(System.identityHashCode(conexion));
                LocalDateTime ahora = LocalDateTime.now(ZONA);
                if (!inicio.isAfter(ahora)) {
                    throw new CitasException(HttpStatus.BAD_REQUEST,
                            "No se puede reservar un hueco que ya ha pasado.");
                }
                if (citasDao.existeCitaFuturaConfirmada(conexion, usuarioId, ahora)) {
                    throw new CitasException(HttpStatus.CONFLICT,
                            "Ya tienes una cita futura confirmada. Cancelala antes de reservar otra.");
                }
                List<LocalTime> disponibles = huecosDisponibles(conexion, inicio.toLocalDate(), ahora);
                if (!disponibles.contains(inicio.toLocalTime())) {
                    throw new CitasException(HttpStatus.CONFLICT,
                            "Ese hueco ya no esta disponible. Actualiza el calendario y elige otro.");
                }
                LocalDateTime fin = inicio.plusMinutes(DURACION_CITA_MINUTOS);
                long id = citasDao.insertarCita(conexion, usuarioId, inicio, fin);
                return respuesta(id, inicio, fin, "CONFIRMADA");
            } catch (SQLException e) {
                throw new RuntimeException("Fallo al reservar en la prueba", e);
            }
        });
    }

    /**
     * Replica {@code CitasService.cancelar}: lee la cita con {@code FOR UPDATE}, valida estado
     * y plazo de cancelacion y la marca CANCELADA.
     */
    private CitaResponse cancelar(Long usuarioId, long citaId) {
        return transaccion.execute(status -> {
            try {
                Connection conexion = DataSourceUtils.getConnection(dataSource);
                conexionesUsadas.add(System.identityHashCode(conexion));
                CitasDao.CitaFila cita = citasDao.buscarCitaDeUsuario(conexion, citaId, usuarioId)
                        .orElseThrow(() -> new CitasException(HttpStatus.NOT_FOUND,
                                "No se encontro una cita con ese identificador para tu cuenta."));
                if (!"CONFIRMADA".equals(cita.estado())) {
                    throw new CitasException(HttpStatus.CONFLICT, "La cita ya no esta confirmada.");
                }
                LocalDateTime ahora = LocalDateTime.now(ZONA);
                LocalDateTime limite = limiteCancelacion(cita.inicio());
                if (!ahora.isBefore(cita.inicio()) || ahora.isAfter(limite)) {
                    throw new CitasException(HttpStatus.CONFLICT,
                            "La cita solo se puede cancelar hasta las 23:59 del penultimo dia anterior.");
                }
                if (citasDao.cancelarCita(conexion, citaId, usuarioId) != 1) {
                    throw new CitasException(HttpStatus.CONFLICT, "La cita ya no se puede cancelar.");
                }
                return respuesta(cita.id(), cita.inicio(), cita.fin(), "CANCELADA");
            } catch (SQLException e) {
                throw new RuntimeException("Fallo al cancelar en la prueba", e);
            }
        });
    }

    /** Calcula los inicios libres de una fecha con el mismo criterio que HorarioCitas. */
    private List<LocalTime> huecosDisponibles(Connection conexion, LocalDate fecha, LocalDateTime ahora)
            throws SQLException {
        if (citasDao.buscarDiasBloqueados(conexion, fecha, fecha).contains(fecha)) {
            return List.of();
        }
        if (fecha.getDayOfWeek().getValue() >= 6) {
            return List.of();
        }
        List<CitasDao.IntervaloCita> ocupadas = citasDao.buscarCitasConfirmadas(
                conexion, fecha.atStartOfDay(), fecha.plusDays(1).atStartOfDay());
        List<CitasDao.BloqueoHorario> bloqueos =
                citasDao.buscarBloqueosHorario(conexion, fecha, fecha).getOrDefault(fecha, List.of());
        List<LocalTime> libres = new ArrayList<>();
        for (LocalTime hora : INICIOS) {
            LocalDateTime candidato = fecha.atTime(hora);
            LocalDateTime candidatoFin = candidato.plusMinutes(DURACION_CITA_MINUTOS);
            boolean solapa = ocupadas.stream().anyMatch(cita ->
                    candidato.isBefore(cita.fin()) && candidatoFin.isAfter(cita.inicio()));
            boolean bloqueado = bloqueos.stream().anyMatch(bloqueo ->
                    candidato.isBefore(fecha.atTime(bloqueo.fin()))
                            && candidatoFin.isAfter(fecha.atTime(bloqueo.inicio())));
            if (candidato.isAfter(ahora) && !solapa && !bloqueado) {
                libres.add(hora);
            }
        }
        return libres;
    }

    private static CitaResponse respuesta(long id, LocalDateTime inicio, LocalDateTime fin, String estado) {
        return new CitaResponse(
                id,
                inicio.atZone(ZONA).toOffsetDateTime(),
                fin.atZone(ZONA).toOffsetDateTime(),
                estado,
                "CONFIRMADA".equals(estado),
                limiteCancelacion(inicio).atZone(ZONA).toOffsetDateTime());
    }

    private static LocalDateTime limiteCancelacion(LocalDateTime inicio) {
        return inicio.toLocalDate().minusDays(2).atTime(23, 59, 59, 999_999_999);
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
     * Lanza todas las operaciones a la vez. Cada hilo obtiene su propia conexion al abrir su
     * {@link TransactionTemplate} con {@code REQUIRES_NEW}; la identidad de esas conexiones se
     * registra para comprobar que son distintas.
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
                try {
                    return new Resultado(operacion.ejecutar(posicion), null);
                } catch (Throwable error) {
                    return new Resultado(null, error);
                }
            }));
        }

        List<Resultado> resultados = new ArrayList<>();
        for (Future<Resultado> futuro : futuros) {
            resultados.add(futuro.get(60, TimeUnit.SECONDS));
        }
        assertEquals(participantes, hilos.size(),
                "Cada operacion concurrente debe ejecutarse en un hilo distinto");
        return resultados;
    }

    private record Resultado(CitaResponse respuesta, Throwable error) {

        boolean correcta() {
            return error == null && respuesta != null;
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

    /**
     * Devuelve los nombres de bloqueo propios del hueco que siguen ocupados. Solo consulta
     * {@code IS_FREE_LOCK} sobre nombres conocidos: no libera bloqueos de otras sesiones.
     */
    private List<String> nombresDeReservaOcupados(LocalDateTime inicio) throws SQLException {
        List<String> ocupados = new ArrayList<>();
        String nombre = "hair:reserva:hueco:" + inicio;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("SELECT IS_FREE_LOCK(?)")) {
            statement.setString(1, nombre);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new SQLException("IS_FREE_LOCK no devolvio resultado");
                }
                if (resultSet.getInt(1) != 1) {
                    ocupados.add(nombre);
                }
            }
        }
        return ocupados;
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
            return connection.getCatalog().toLowerCase(Locale.ROOT);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
