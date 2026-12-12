package es.hair.backend.citas.dao;

import es.hair.backend.citas.TestDatabaseSafety;
import es.hair.backend.citas.AgendaAdminDao;
import es.hair.backend.citas.model.Cita;
import es.hair.backend.citas.model.EstadoCita;
import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.Usuario;
import es.hair.backend.auth.UsuarioDao;
import es.hair.backend.auth.UsuarioEliminacionDao;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
class CitaDaoIntegrationTest {

    @Autowired
    private CitaDao citaDao;

    @Autowired
    private AgendaAdminDao agendaAdminDao;

    @Autowired
    private UsuarioDao usuarioDao;

    @Autowired
    private UsuarioEliminacionDao eliminacionDao;

    @Autowired
    private DataSource dataSource;

    @Value("${spring.datasource.url}")
    private String datasourceUrl;

    private Long usuarioId;
    private Long otroUsuarioId;
    private LocalDateTime horaBase;

    @BeforeEach
    void prepararUsuarios() throws SQLException {
        TestDatabaseSafety.assumeOnlyTestDatabase(datasourceUrl);
        usuarioId = crearUsuario();
        otroUsuarioId = crearUsuario();
        horaBase = LocalDate.now().plusDays(20).atTime(10, 0).withNano(0);
    }

    @Test
    void insertaYRecuperaUnaCita() {
        Long citaId = insertarCita(usuarioId, horaBase, EstadoCita.CONFIRMADA);

        Cita cita = citaDao.buscarPorId(citaId).orElseThrow();

        assertEquals(citaId, cita.id());
        assertEquals(usuarioId, cita.usuarioId());
        assertEquals(horaBase, cita.inicio());
        assertEquals(horaBase.plusMinutes(40), cita.fin());
        assertEquals(EstadoCita.CONFIRMADA, cita.estado());
        assertNotNull(cita.createdAt());
        assertNotNull(cita.updatedAt());
    }

    @Test
    void filtraCitasPorUsuarioYDetectaSoloSusCitasFuturasConfirmadas() {
        Long propia = insertarCita(usuarioId, horaBase, EstadoCita.CONFIRMADA);
        insertarCita(otroUsuarioId, horaBase.plusHours(1), EstadoCita.CONFIRMADA);

        List<Cita> citas = citaDao.buscarPorUsuario(usuarioId);

        assertEquals(1, citas.size());
        assertEquals(propia, citas.getFirst().id());
        assertTrue(citaDao.buscarCitaFuturaConfirmada(
                usuarioId, horaBase.minusMinutes(1), null).isPresent());
        assertTrue(citaDao.buscarCitaFuturaConfirmada(
                otroUsuarioId, horaBase.minusMinutes(1), null).isPresent());
        assertFalse(citaDao.buscarCitaFuturaConfirmada(
                usuarioId, horaBase.minusMinutes(1), propia).isPresent());
    }

    @Test
    void unaCitaCanceladaNoCuentaComoCitaFuturaConfirmada() {
        Long citaId = insertarCita(usuarioId, horaBase, EstadoCita.CONFIRMADA);
        LocalDateTime referencia = horaBase.minusMinutes(1);

        assertTrue(citaDao.buscarCitaFuturaConfirmada(usuarioId, referencia, null).isPresent());
        assertTrue(citaDao.cancelarConfirmadaPorId(citaId));

        assertFalse(citaDao.buscarCitaFuturaConfirmada(usuarioId, referencia, null).isPresent());
    }

    @Test
    void filtraPorEstadoYFecha() {
        Long confirmada = insertarCita(usuarioId, horaBase, EstadoCita.CONFIRMADA);
        Long cancelada = insertarCita(
                usuarioId, horaBase.plusHours(1), EstadoCita.CANCELADA);
        insertarCita(usuarioId, horaBase.plusDays(1), EstadoCita.CONFIRMADA);
        LocalDate fecha = horaBase.toLocalDate();

        assertEquals(List.of(confirmada), citaDao.buscarPorFechaYEstado(
                fecha, EstadoCita.CONFIRMADA).stream().map(Cita::id).toList());
        assertEquals(List.of(cancelada), citaDao.buscarPorFechaYEstado(
                fecha, EstadoCita.CANCELADA).stream().map(Cita::id).toList());
        assertEquals(2, citaDao.buscarPorFechaYEstado(fecha, null).size());
    }

    @Test
    void buscaSolapamientosConIntervalosSemiabiertosYExcluyeCanceladas() {
        Long solapada = insertarCita(
                usuarioId, horaBase.minusMinutes(20), EstadoCita.CONFIRMADA);
        insertarCita(usuarioId, horaBase, EstadoCita.CANCELADA);
        insertarCita(usuarioId, horaBase.plusHours(1), EstadoCita.CONFIRMADA);
        insertarCita(
                usuarioId, horaBase.minusMinutes(40), EstadoCita.CONFIRMADA);

        List<Cita> solapamientos = citaDao.buscarSolapamientosConfirmados(
                horaBase, horaBase.plusHours(1));

        assertEquals(List.of(solapada), solapamientos.stream().map(Cita::id).toList());
    }

    @Test
    void cancelaCondicionalmenteSoloUnaCitaConfirmada() {
        Long citaId = insertarCita(usuarioId, horaBase, EstadoCita.CONFIRMADA);
        Long canceladaId = insertarCita(
                usuarioId, horaBase.plusHours(1), EstadoCita.CANCELADA);

        assertTrue(citaDao.cancelarConfirmadaPorId(citaId));
        assertFalse(citaDao.cancelarConfirmadaPorId(citaId));
        assertFalse(citaDao.cancelarConfirmadaPorId(canceladaId));
        assertEquals(EstadoCita.CANCELADA,
                citaDao.buscarPorId(citaId).orElseThrow().estado());
    }

    @Test
    void cancelaSoloConfirmadasSolapadasConElIntervalo() {
        Long solapada = insertarCita(
                usuarioId, horaBase.minusMinutes(20), EstadoCita.CONFIRMADA);
        Long canceladaSolapada = insertarCita(
                usuarioId, horaBase, EstadoCita.CANCELADA);
        Long terminaEnElInicio = insertarCita(
                usuarioId, horaBase.minusMinutes(40), EstadoCita.CONFIRMADA);
        Long empiezaEnElFin = insertarCita(
                usuarioId, horaBase.plusHours(1), EstadoCita.CONFIRMADA);

        int afectadas = citaDao.cancelarConfirmadasSolapadasEnIntervalo(
                horaBase, horaBase.plusHours(1));

        assertEquals(1, afectadas);
        assertEquals(EstadoCita.CANCELADA,
                citaDao.buscarPorId(solapada).orElseThrow().estado());
        assertEquals(EstadoCita.CANCELADA,
                citaDao.buscarPorId(canceladaSolapada).orElseThrow().estado());
        assertEquals(EstadoCita.CONFIRMADA,
                citaDao.buscarPorId(terminaEnElInicio).orElseThrow().estado());
        assertEquals(EstadoCita.CONFIRMADA,
                citaDao.buscarPorId(empiezaEnElFin).orElseThrow().estado());
    }

    @Test
    void persisteYConsultaBloqueosAdministrativosDeDiaYHorario() {
        LocalDate fecha = LocalDate.now().plusDays(80);

        assertEquals(1, agendaAdminDao.insertarDiaBloqueado(fecha, "Cierre de prueba"));
        assertEquals("Cierre de prueba",
                agendaAdminDao.buscarDiasBloqueados(fecha, fecha).getFirst().motivo());

        Long bloqueoId = agendaAdminDao.insertarBloqueoHorario(
                fecha, java.time.LocalTime.of(10, 0), java.time.LocalTime.of(10, 40), "Pausa");
        var bloqueo = agendaAdminDao.buscarBloqueoHorarioPorId(bloqueoId).orElseThrow();

        assertEquals(fecha, bloqueo.fecha());
        assertEquals(java.time.LocalTime.of(10, 0), bloqueo.horaInicio());
        assertEquals(1, agendaAdminDao.eliminarBloqueoHorario(bloqueoId));
        assertEquals(1, agendaAdminDao.eliminarDiaBloqueado(fecha));
    }

    @Test
    void eliminaFirebaseDeFormaDuraderaYAnonimizaConservandoLaFilaDeUsuario() {
        int solicitudesExistentes = contarSolicitudesEliminacion();
        assertEquals(0, solicitudesExistentes,
                "La base aislada no debe contener solicitudes de eliminación ajenas a esta prueba");
        Usuario usuario = usuarioDao.buscarPorId(usuarioId).orElseThrow();
        usuarioDao.actualizarEstadoPorId(usuarioId, EstadoUsuario.INACTIVO);
        Long solicitudId = eliminacionDao.crearSolicitud(usuarioId, usuario.firebaseUid());
        LocalDateTime ahora = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).plusDays(1);

        var reclamadas = eliminacionDao.reclamarPendientes(
                ahora, ahora.plusMinutes(5), 10);

        assertEquals(1, reclamadas.size());
        assertEquals(solicitudId, reclamadas.getFirst().id());
        assertEquals(1, reclamadas.getFirst().intentos());
        assertTrue(eliminacionDao.marcarCompletada(
                reclamadas.getFirst(), ahora.plusMinutes(1)));

        Usuario anonimizado = usuarioDao.buscarPorId(usuarioId).orElseThrow();
        assertEquals("Cuenta eliminada", anonimizado.nombre());
        assertEquals("deleted-" + usuarioId, anonimizado.firebaseUid());
        assertEquals(EstadoUsuario.INACTIVO, anonimizado.estado());
        assertTrue(anonimizado.email().startsWith("eliminado+"));
    }

    private Long insertarCita(Long usuario, LocalDateTime inicio, EstadoCita estado) {
        return citaDao.insertar(new Cita(
                null,
                usuario,
                inicio,
                inicio.plusMinutes(40),
                estado,
                null,
                null
        ));
    }

    private Long crearUsuario() throws SQLException {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO usuario (nombre, apellidos, email, firebase_uid, estado)
                VALUES (?, ?, ?, ?, 'ACTIVO')
                """, PreparedStatement.RETURN_GENERATED_KEYS)) {
            String unique = java.util.UUID.randomUUID().toString();
            statement.setString(1, "DAO Test");
            statement.setString(2, "Usuario");
            statement.setString(3, "cita-dao-" + unique + "@example.invalid");
            statement.setString(4, "cita-dao-" + unique);
            statement.executeUpdate();

            try (ResultSet generatedKeys = statement.getGeneratedKeys()) {
                if (!generatedKeys.next()) {
                    throw new SQLException("La creación del usuario de prueba no devolvió ID");
                }
                return generatedKeys.getLong(1);
            }
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private int contarSolicitudesEliminacion() {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM usuario_eliminacion_pendiente");
             ResultSet resultSet = statement.executeQuery()) {
            if (!resultSet.next()) {
                throw new IllegalStateException("No se pudo contar las solicitudes de eliminación");
            }
            return resultSet.getInt(1);
        } catch (SQLException e) {
            throw new IllegalStateException("No se pudieron consultar solicitudes de eliminación", e);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
