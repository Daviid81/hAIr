package es.hair.backend.citas.exception;

public class CitaNoEncontradaException extends RuntimeException {

    public CitaNoEncontradaException(Long citaId) {
        super("No se encontró la cita con ID " + citaId);
    }
}
