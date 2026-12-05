package es.hair.backend.citas;

import org.springframework.http.HttpStatus;

public class CitasException extends RuntimeException {

    private final HttpStatus status;

    public CitasException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
