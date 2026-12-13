package es.hair.backend.common.controller;

import es.hair.backend.citas.CitasException;
import es.hair.backend.auth.exception.RepositorioException;
import es.hair.backend.auth.exception.UsuarioDuplicadoException;
import es.hair.backend.auth.ReservaCorreoDao;
import es.hair.backend.citas.exception.CitaFuturaExistenteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Map<String, String>> solicitudInvalida(Exception e) {
        return respuesta(HttpStatus.BAD_REQUEST, "La solicitud no es válida.");
    }

    @ExceptionHandler(UsuarioDuplicadoException.class)
    public ResponseEntity<Map<String, String>> usuarioDuplicado(UsuarioDuplicadoException e) {
        return respuesta(HttpStatus.CONFLICT, "Ya existe una cuenta con esos datos.");
    }

    @ExceptionHandler(ReservaCorreoDao.ConflictoReservaCorreoException.class)
    public ResponseEntity<Map<String, String>> conflictoReservaCorreo(
            ReservaCorreoDao.ConflictoReservaCorreoException e) {
        return respuesta(HttpStatus.CONFLICT, "La reserva de correo entra en conflicto con una operación anterior.");
    }

    @ExceptionHandler(CitaFuturaExistenteException.class)
    public ResponseEntity<Map<String, Object>> citaFuturaExistente(CitaFuturaExistenteException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "mensaje", e.getMessage(),
                "citaId", e.citaId(),
                "inicio", e.inicio()));
    }

    @ExceptionHandler(CitasException.class)
    public ResponseEntity<Map<String, String>> errorCitas(CitasException e) {
        return respuesta(e.status(), e.getMessage());
    }

    @ExceptionHandler(RepositorioException.class)
    public ResponseEntity<Map<String, String>> errorRepositorio(RepositorioException e) {
        log.error("Error interno al acceder a los datos de usuario", e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo completar la solicitud.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Map<String, String>> recursoNoEncontrado(NoResourceFoundException e) {
        return respuesta(HttpStatus.NOT_FOUND, "La ruta solicitada no existe.");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, String>> metodoNoPermitido(HttpRequestMethodNotSupportedException e) {
        return respuesta(HttpStatus.METHOD_NOT_ALLOWED, "El método HTTP no está permitido para esta ruta.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> errorNoControlado(Exception e) {
        if (e instanceof ErrorResponse errorResponse) {
            HttpStatus status = HttpStatus.valueOf(errorResponse.getStatusCode().value());
            if (!status.is5xxServerError()) {
                return respuesta(status, "La solicitud no se pudo completar.");
            }
        }
        log.error("Error no controlado en la API", e);
        return respuesta(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo completar la solicitud.");
    }

    private ResponseEntity<Map<String, String>> respuesta(HttpStatus status, String mensaje) {
        return ResponseEntity.status(status).body(Map.of("mensaje", mensaje));
    }
}
