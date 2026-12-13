package es.hair.backend.auth;

import com.google.firebase.auth.FirebaseAuthException;
import es.hair.backend.auth.UsuarioEliminacionDao.TrabajoEliminacion;
import es.hair.backend.auth.exception.RepositorioException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Component
public class UsuarioEliminacionWorker {

    private static final Logger log = LoggerFactory.getLogger(UsuarioEliminacionWorker.class);
    private static final int TAMANO_LOTE = 10;
    private static final int DURACION_LEASE_MINUTOS = 5;

    private final UsuarioEliminacionDao eliminacionDao;
    private final FirebaseTokenVerifier firebase;
    private final Clock clock;

    public UsuarioEliminacionWorker(
            UsuarioEliminacionDao eliminacionDao,
            FirebaseTokenVerifier firebase,
            Clock clock) {
        this.eliminacionDao = Objects.requireNonNull(eliminacionDao);
        this.firebase = Objects.requireNonNull(firebase);
        this.clock = Objects.requireNonNull(clock);
    }

    @Scheduled(fixedDelayString = "${app.account-deletion.poll-interval-ms:30000}")
    public void procesarPendientes() {
        LocalDateTime ahora = LocalDateTime.now(clock);
        List<TrabajoEliminacion> trabajos = eliminacionDao.reclamarPendientes(
                ahora, ahora.plusMinutes(DURACION_LEASE_MINUTOS), TAMANO_LOTE);
        for (TrabajoEliminacion trabajo : trabajos) {
            procesar(trabajo);
        }
    }

    private void procesar(TrabajoEliminacion trabajo) {
        try {
            firebase.eliminarUsuario(trabajo.firebaseUid());
        } catch (FirebaseAuthException e) {
            reintentar(trabajo, "FIREBASE_" + Objects.toString(e.getAuthErrorCode(), "UNKNOWN"));
            log.error("Firebase rechazó la eliminación de la cuenta; solicitud={}, intento={}",
                    trabajo.id(), trabajo.intentos(), e);
            return;
        } catch (FirebaseTokenVerifier.FirebaseAuthNoConfiguradoException e) {
            reintentar(trabajo, "FIREBASE_NO_CONFIGURADO");
            log.error("Firebase no está configurado para eliminar la cuenta; solicitud={}",
                    trabajo.id(), e);
            return;
        } catch (IllegalArgumentException e) {
            reintentar(trabajo, "UID_FIREBASE_INVALIDO");
            log.error("El UID de Firebase de una solicitud de eliminación no es válido; solicitud={}",
                    trabajo.id(), e);
            return;
        }

        try {
            if (!eliminacionDao.marcarCompletada(trabajo, LocalDateTime.now(clock))) {
                log.warn("Se perdió el lease antes de completar la eliminación; solicitud={}",
                        trabajo.id());
            }
        } catch (RepositorioException e) {
            log.error("Firebase eliminó la cuenta, pero no se pudo finalizar la solicitud; "
                    + "se reintentará de forma idempotente; solicitud={}", trabajo.id(), e);
        }
    }

    private void reintentar(TrabajoEliminacion trabajo, String codigoError) {
        long minutos = Math.min(1L << Math.min(trabajo.intentos() - 1, 11), 1440L);
        LocalDateTime siguiente = LocalDateTime.now(clock).plusMinutes(minutos);
        if (!eliminacionDao.programarReintento(trabajo, siguiente, codigoError)) {
            log.warn("Se perdió el lease antes de programar el reintento; solicitud={}",
                    trabajo.id());
        }
    }
}
