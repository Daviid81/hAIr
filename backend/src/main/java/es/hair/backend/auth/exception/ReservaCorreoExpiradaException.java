package es.hair.backend.auth.exception;

public class ReservaCorreoExpiradaException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ReservaCorreoExpiradaException() {
        super("La reserva de correo ha expirado y no puede reintentarse.");
    }
}
