package es.hair.backend.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;

@Repository
public class UsuarioDao {

    private static final RowMapper<UsuarioAuth> ROW_MAPPER = (resultSet, rowNumber) ->
            new UsuarioAuth(
                    resultSet.getLong("id"),
                    resultSet.getString("nombre"),
                    resultSet.getString("apellidos"),
                    resultSet.getString("email"),
                    resultSet.getString("password_hash"),
                    resultSet.getString("google_sub"),
                    resultSet.getString("rol"),
                    resultSet.getBoolean("activo"));

    private static final String SELECT_COLUMNS =
            "SELECT id, nombre, apellidos, email, password_hash, google_sub, rol, activo FROM usuario ";

    private final JdbcTemplate jdbcTemplate;

    public UsuarioDao(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<UsuarioAuth> findByEmail(String email) {
        return queryOne(SELECT_COLUMNS + "WHERE email = ?", email);
    }

    public Optional<UsuarioAuth> findByGoogleSub(String googleSub) {
        return queryOne(SELECT_COLUMNS + "WHERE google_sub = ?", googleSub);
    }

    public Optional<UsuarioAuth> findById(long id) {
        return queryOne(SELECT_COLUMNS + "WHERE id = ?", id);
    }

    public void linkGoogleAccount(long id, String googleSub) {
        jdbcTemplate.update(
                "UPDATE usuario SET google_sub = ? WHERE id = ? AND google_sub IS NULL",
                googleSub,
                id);
    }

    public UsuarioAuth createGoogleUser(
            String nombre, String apellidos, String email, String googleSub) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO usuario (nombre, apellidos, email, google_sub) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, nombre);
            statement.setString(2, apellidos);
            statement.setString(3, email);
            statement.setString(4, googleSub);
            return statement;
        }, keyHolder);

        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("MySQL no devolvió el id del usuario creado.");
        }
        return findById(generatedId.longValue())
                .orElseThrow(() -> new IllegalStateException("No se encontró el usuario creado."));
    }

    private Optional<UsuarioAuth> queryOne(String sql, Object parameter) {
        List<UsuarioAuth> results = jdbcTemplate.query(sql, ROW_MAPPER, parameter);
        return results.stream().findFirst();
    }
}
