package es.hair.backend.citas.integration;

import es.hair.backend.auth.EstadoUsuario;
import es.hair.backend.auth.Rol;
import es.hair.backend.auth.Usuario;
import es.hair.backend.auth.UsuarioDao;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UsuarioConsultaAdapterTest {

    private final UsuarioDao usuarioDao = mock(UsuarioDao.class);
    private final UsuarioConsultaAdapter adapter = new UsuarioConsultaAdapter(usuarioDao);

    @Test
    void soloPermiteReservasParaUsuariosActivos() {
        Usuario activo = usuario(7L, EstadoUsuario.ACTIVO);
        Usuario inactivo = usuario(8L, EstadoUsuario.INACTIVO);
        when(usuarioDao.buscarPorId(7L)).thenReturn(Optional.of(activo));
        when(usuarioDao.buscarPorId(8L)).thenReturn(Optional.of(inactivo));

        assertTrue(adapter.obtenerUsuarioActivoParaCita(7L).isPresent());
        assertTrue(adapter.obtenerUsuarioActivoParaCita(8L).isEmpty());
    }

    @Test
    void obtieneLosDatosDeClienteEnUnaConsultaPorLote() {
        Usuario usuario = usuario(7L, EstadoUsuario.ACTIVO);
        when(usuarioDao.buscarPorIds(Set.of(7L))).thenReturn(Map.of(7L, usuario));

        assertEquals(
                new UsuarioConsulta.DatosClienteCita(
                        7L, "Ada", "Lovelace", "600000001", "ada-7@example.invalid"),
                adapter.obtenerDatosClientesPorIds(Set.of(7L)).get(7L));
    }

    private Usuario usuario(Long id, EstadoUsuario estado) {
        return new Usuario(
                id,
                "firebase-" + id,
                "Ada",
                "Lovelace",
                "ada-" + id + "@example.invalid",
                "600000001",
                Rol.CLIENTE,
                estado,
                LocalDateTime.of(2026, 1, 1, 0, 0));
    }
}
