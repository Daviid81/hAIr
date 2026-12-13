package es.hair.backend.ai;

/** La IA no está disponible (límite de uso, error de red o respuesta inválida). Se traduce a HTTP 503. */
public class AiUnavailableException extends RuntimeException {

    public enum Tipo {
        CONFIGURACION,
        LIMITE,
        PROVEEDOR,
        CONEXION,
        TIEMPO_AGOTADO,
        RESPUESTA_INVALIDA
    }

    private final int retryAfterSeconds;
    private final Tipo tipo;

    public AiUnavailableException(String message, int retryAfterSeconds) {
        this(message, retryAfterSeconds, Tipo.PROVEEDOR);
    }

    public AiUnavailableException(String message, int retryAfterSeconds, Tipo tipo) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
        this.tipo = tipo;
    }

    public int getRetryAfterSeconds() {
        return retryAfterSeconds;
    }

    public Tipo getTipo() {
        return tipo;
    }
}
