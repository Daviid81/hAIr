package es.hair.backend.common.controller;

import es.hair.backend.auth.ReservaCorreoDao.ConflictoReservaCorreoException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GlobalExceptionHandlerTest {

    @Test
    void conflictoDeReservaDeCorreoSeDevuelveComoConflict() {
        var response = new GlobalExceptionHandler().conflictoReservaCorreo(
                new ConflictoReservaCorreoException("Clave reutilizada con otros datos"));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("La reserva de correo entra en conflicto con una operación anterior.",
                response.getBody().get("mensaje"));
    }
}
