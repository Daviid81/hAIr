package es.hair.backend.ai.port;

import java.util.List;

/** Consulta las citas propias del usuario autenticado. */
public interface CitasPort {

    /** Cita futura y citas del historial del usuario. */
    List<CitaResumen> citasDelUsuario(long usuarioId);
}
