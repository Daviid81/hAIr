package es.hair.backend.citas.integration;

import es.hair.backend.auth.Usuario;
import es.hair.backend.auth.UsuarioDao;
import es.hair.backend.citas.integration.UsuarioConsulta.DatosClienteCita;
import es.hair.backend.citas.integration.UsuarioConsulta.UsuarioActivoParaCita;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class UsuarioConsultaAdapter implements UsuarioConsulta {

    private final UsuarioDao usuarioDao;

    public UsuarioConsultaAdapter(UsuarioDao usuarioDao) {
        this.usuarioDao = Objects.requireNonNull(usuarioDao);
    }

    @Override
    public Optional<UsuarioActivoParaCita> obtenerUsuarioActivoParaCita(Long usuarioId) {
        return usuarioDao.buscarPorId(usuarioId)
                .filter(Usuario::activo)
                .map(usuario -> new UsuarioActivoParaCita(usuario.id()));
    }

    @Override
    public Map<Long, DatosClienteCita> obtenerDatosClientesPorIds(Set<Long> usuarioIds) {
        Objects.requireNonNull(usuarioIds, "Los IDs de usuario son obligatorios");
        return usuarioDao.buscarPorIds(usuarioIds).values().stream()
                .collect(Collectors.toUnmodifiableMap(
                        Usuario::id,
                        usuario -> new DatosClienteCita(
                                usuario.id(),
                                usuario.nombre(),
                                usuario.apellidos(),
                                usuario.telefono(),
                                usuario.email())));
    }
}
