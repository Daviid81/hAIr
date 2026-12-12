package es.hair.backend.citas.integration;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface UsuarioConsulta {

    Optional<UsuarioActivoParaCita> obtenerUsuarioActivoParaCita(Long usuarioId);

    Map<Long, DatosClienteCita> obtenerDatosClientesPorIds(Set<Long> usuarioIds);

    record UsuarioActivoParaCita(Long id) {
    }

    record DatosClienteCita(
            Long id,
            String nombre,
            String apellidos,
            String telefono,
            String email
    ) {
    }
}
