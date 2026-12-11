package es.hair.backend.citas;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.common.JsonSafeId;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Repository
public class CitasDao {

    public record IntervaloCita(LocalDateTime inicio, LocalDateTime fin) {
    }

    public record BloqueoHorario(LocalDate fecha, LocalTime inicio, LocalTime fin) {
    }

    public record CitaFila(Long id, LocalDateTime inicio, LocalDateTime fin, String estado) {
    }

    public Set<LocalDate> buscarDiasBloqueados(Connection connection, LocalDate desde, LocalDate hasta) {
        // Se leen los cierres del rango para excluir primero los días bloqueados del calendario.
        String sql = "SELECT fecha FROM dia_bloqueado WHERE fecha >= ? AND fecha <= ?";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, desde);
            statement.setObject(2, hasta);
            try (ResultSet result = statement.executeQuery()) {
                Set<LocalDate> fechas = new HashSet<>();
                while (result.next()) {
                    fechas.add(result.getObject("fecha", LocalDate.class));
                }
                return fechas;
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudieron consultar los días bloqueados", e);
        }
    }

    public boolean existeArchivoBloqueo(Connection connection, YearMonth mes) {
        // La presencia del archivo mensual permite abrir fines de semana no bloqueados de ese mes.
        String sql = "SELECT 1 FROM archivo_bloqueo WHERE mes = ? AND anio = ? LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, mes.getMonthValue());
            statement.setInt(2, mes.getYear());
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo consultar la plantilla mensual de apertura", e);
        }
    }

    public List<IntervaloCita> buscarCitasConfirmadas(Connection connection,
                                                       LocalDateTime desde,
                                                       LocalDateTime hasta) {
        // Solo las CONFIRMADA ocupan capacidad; CANCELADA se excluye expresamente.
        String sql = """
                SELECT inicio, fin
                FROM cita
                WHERE estado = 'CONFIRMADA' AND inicio < ? AND fin > ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, hasta);
            statement.setObject(2, desde);
            try (ResultSet result = statement.executeQuery()) {
                List<IntervaloCita> citas = new ArrayList<>();
                while (result.next()) {
                    citas.add(new IntervaloCita(
                            result.getObject("inicio", LocalDateTime.class),
                            result.getObject("fin", LocalDateTime.class)));
                }
                return citas;
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudieron consultar las citas confirmadas", e);
        }
    }

    public Map<LocalDate, List<BloqueoHorario>> buscarBloqueosHorario(Connection connection,
                                                                     LocalDate desde,
                                                                     LocalDate hasta) {
        // Se leen los intervalos administrativos para descartar cualquier hueco que se solape.
        String sql = """
                SELECT fecha, hora_inicio, hora_fin
                FROM bloqueo_horario
                WHERE fecha >= ? AND fecha <= ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, desde);
            statement.setObject(2, hasta);
            try (ResultSet result = statement.executeQuery()) {
                Map<LocalDate, List<BloqueoHorario>> bloqueos = new HashMap<>();
                while (result.next()) {
                    LocalDate fecha = result.getObject("fecha", LocalDate.class);
                    bloqueos.computeIfAbsent(fecha, ignored -> new ArrayList<>())
                            .add(new BloqueoHorario(
                                    fecha,
                                    result.getObject("hora_inicio", LocalTime.class),
                                    result.getObject("hora_fin", LocalTime.class)));
                }
                return bloqueos;
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudieron consultar los bloqueos horarios", e);
        }
    }

    public boolean existeCitaFuturaConfirmada(Connection connection, long usuarioId, LocalDateTime ahora) {
        // La regla de una sola cita activa cuenta únicamente las CONFIRMADA futuras de este usuario.
        String sql = """
                SELECT 1 FROM cita
                WHERE usuario_id = ? AND estado = 'CONFIRMADA' AND inicio > ?
                LIMIT 1
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, usuarioId);
            statement.setObject(2, ahora);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo comprobar si el cliente ya tiene una cita activa", e);
        }
    }

    public Optional<CitaFila> buscarCitaDeUsuario(Connection connection, long citaId, long usuarioId) {
        // El filtro por usuario evita consultar o modificar citas de otra cuenta.
        String sql = """
                SELECT id, inicio, fin, estado
                FROM cita
                WHERE id = ? AND usuario_id = ?
                FOR UPDATE
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, citaId);
            statement.setLong(2, usuarioId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapearCita(result)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo consultar la cita del cliente", e);
        }
    }

    public List<CitaFila> buscarCitasDeUsuario(Connection connection, long usuarioId) {
        // Se leen todas las citas propias para separar la futura actual del historial, incluidas canceladas.
        String sql = """
                SELECT id, inicio, fin, estado
                FROM cita
                WHERE usuario_id = ?
                ORDER BY inicio ASC
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, usuarioId);
            try (ResultSet result = statement.executeQuery()) {
                List<CitaFila> citas = new ArrayList<>();
                while (result.next()) {
                    citas.add(mapearCita(result));
                }
                return citas;
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudieron consultar las citas del cliente", e);
        }
    }

    public long insertarCita(Connection connection, long usuarioId, LocalDateTime inicio, LocalDateTime fin) {
        // Se guarda la cita confirmada con inicio/fin para que las consultas detecten solapes de 40 minutos.
        String sql = """
                INSERT INTO cita (usuario_id, inicio, fin, estado)
                VALUES (?, ?, ?, 'CONFIRMADA')
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setLong(1, usuarioId);
            statement.setObject(2, inicio);
            statement.setObject(3, fin);
            if (statement.executeUpdate() != 1) {
                throw new RepositorioException("No se pudo guardar la cita");
            }
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new RepositorioException("La base de datos no devolvió el id de la cita");
                }
                return JsonSafeId.require(keys.getLong(1));
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo guardar la cita", e);
        }
    }

    public int cancelarCita(Connection connection, long citaId, long usuarioId) {
        // Se conserva el registro y se cambia su estado; así permanece en el historial y no ocupa el hueco.
        String sql = """
                UPDATE cita
                SET estado = 'CANCELADA'
                WHERE id = ? AND usuario_id = ? AND estado = 'CONFIRMADA'
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, citaId);
            statement.setLong(2, usuarioId);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo cancelar la cita", e);
        }
    }

    public boolean adquirirBloqueoReserva(Connection connection, String nombre) {
        // El bloqueo asesorado serializa reservas del mismo cliente y del mismo hueco entre instancias del backend.
        String sql = "SELECT GET_LOCK(?, 10)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, nombre);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getInt(1) == 1;
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo bloquear temporalmente la reserva", e);
        }
    }

    public void liberarBloqueoReserva(Connection connection, String nombre) {
        // Se libera cada bloqueo asesorado tras confirmar o revertir la transacción.
        String sql = "SELECT RELEASE_LOCK(?)";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, nombre);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next() || result.getInt(1) != 1) {
                    throw new RepositorioException("No se pudo liberar el bloqueo temporal de la reserva");
                }
            }
        } catch (SQLException e) {
            throw new RepositorioException("No se pudo liberar el bloqueo temporal de la reserva", e);
        }
    }

    private CitaFila mapearCita(ResultSet result) throws SQLException {
        return new CitaFila(
                JsonSafeId.require(result.getLong("id")),
                result.getObject("inicio", LocalDateTime.class),
                result.getObject("fin", LocalDateTime.class),
                result.getString("estado"));
    }
}
