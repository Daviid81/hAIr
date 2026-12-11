package es.hair.backend.auth;

import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.common.JsonSafeId;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.Optional;

@Repository
public class UsuarioDao {

    private static final String SELECT_COLUMNS =
            "id, firebase_uid, nombre, apellidos, email, telefono, rol, estado, created_at";

    private final JdbcTemplate jdbcTemplate;

    public UsuarioDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<Usuario> buscarPorFirebaseUid(String firebaseUid) {
        return buscar("SELECT " + SELECT_COLUMNS + " FROM usuario WHERE firebase_uid = ?", firebaseUid);
    }

    public Optional<Usuario> buscarPorEmail(String email) {
        validarEmail(email);
        return buscar("SELECT " + SELECT_COLUMNS
                + " FROM usuario WHERE email = ? AND estado <> 'INACTIVO'", email);
    }

    public Optional<Usuario> buscarPorId(long id) {
        String sql = "SELECT " + SELECT_COLUMNS + " FROM usuario WHERE id = ?";
        return buscar(sql, id);
    }

    public Usuario crearDesdeFirebase(
            String firebaseUid, String nombre, String apellidos, String email, EstadoUsuario estado) {
        validarEmail(email);
        String sql = """
                INSERT INTO usuario (firebase_uid, nombre, apellidos, email, rol, estado)
                VALUES (?, ?, ?, ?, 'CLIENTE', ?)
                """;
        KeyHolder keyHolder = new GeneratedKeyHolder();
        try {
            int inserted = jdbcTemplate.update(connection -> {
                PreparedStatement statement =
                        connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                statement.setString(1, firebaseUid);
                statement.setString(2, valorObligatorio(nombre, "Usuario"));
                statement.setString(3, valorObligatorio(apellidos, "Sin especificar"));
                statement.setString(4, email);
                statement.setString(5, estado.name());
                return statement;
            }, keyHolder);
            if (inserted != 1) {
                throw new RepositorioException("No se pudo crear el usuario");
            }
        } catch (DuplicateKeyException e) {
            throw new UsuarioDuplicadoException();
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo crear el usuario", e);
        }

        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new RepositorioException("La base de datos no devolvió el id del usuario");
        }
        return buscarPorId(JsonSafeId.require(generatedId.longValue()))
                .orElseThrow(() -> new RepositorioException("No se encontró el usuario recién creado"));
    }

    private String valorObligatorio(String valor, String valorPredeterminado) {
        return valor == null || valor.isBlank() ? valorPredeterminado : valor.trim();
    }

    public Usuario actualizarIdentidad(String firebaseUid, String email, EstadoUsuario estado) {
        validarEmail(email);
        String sql = "UPDATE usuario SET email = ?, estado = ? WHERE firebase_uid = ?";
        try {
            int updated = jdbcTemplate.update(sql, email, estado.name(), firebaseUid);
            if (updated != 1) {
                throw new RepositorioException("No se pudo actualizar exactamente un usuario");
            }
        } catch (DuplicateKeyException e) {
            throw new UsuarioDuplicadoException();
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo actualizar la identidad del usuario", e);
        }
        return buscarPorFirebaseUid(firebaseUid)
                .orElseThrow(() -> new RepositorioException("No se encontró el usuario actualizado"));
    }

    public Usuario actualizarEstado(String firebaseUid, EstadoUsuario estado) {
        try {
            int updated = jdbcTemplate.update(
                    "UPDATE usuario SET estado = ? WHERE firebase_uid = ?", estado.name(), firebaseUid);
            if (updated != 1) {
                throw new RepositorioException("No se pudo actualizar exactamente un usuario");
            }
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo actualizar el estado del usuario", e);
        }
        return buscarPorFirebaseUid(firebaseUid)
                .orElseThrow(() -> new RepositorioException("No se encontró el usuario actualizado"));
    }

    private void validarEmail(String email) {
        if (email == null || email.isEmpty()
                || esEspacioEnBlanco(email.charAt(0))
                || esEspacioEnBlanco(email.charAt(email.length() - 1))) {
            throw new IllegalArgumentException(
                    "El correo no puede ser nulo, vacío ni comenzar o terminar con espacios.");
        }
    }

    private boolean esEspacioEnBlanco(char character) {
        return Character.isWhitespace(character) || Character.isSpaceChar(character);
    }

    private Optional<Usuario> buscar(String sql, Object valor) {
        try {
            return jdbcTemplate.query(sql, (result, rowNum) -> mapear(result), valor).stream().findFirst();
        } catch (DataAccessException e) {
            throw new RepositorioException("No se pudo consultar el usuario", e);
        }
    }

    private Usuario mapear(ResultSet result) throws SQLException {
        Timestamp createdAt = result.getTimestamp("created_at");
        return new Usuario(
                JsonSafeId.require(result.getLong("id")),
                result.getString("firebase_uid"),
                result.getString("nombre"),
                result.getString("apellidos"),
                result.getString("email"),
                result.getString("telefono"),
                Rol.valueOf(result.getString("rol")),
                EstadoUsuario.valueOf(result.getString("estado")),
                createdAt == null ? null : createdAt.toLocalDateTime());
    }

}
